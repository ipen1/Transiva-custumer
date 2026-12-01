from uuid import uuid4


def verify_grouped_food(request, db, tokens):
    db("""UPDATE orders SET status='finished' WHERE driver='anna_private';
        UPDATE pickup_orders SET status='finished' WHERE driver_username='anna_private';
        UPDATE driver_profiles SET is_online=1,is_busy=0,last_location_at=NOW(),latitude=-.9,longitude=119.9 WHERE user_id=2;
        UPDATE users SET balance=90000 WHERE id=2;
        UPDATE food_restaurants SET is_open=1,latitude=-.915 WHERE id=112;
        UPDATE food_restaurants SET is_open=1 WHERE id=111;
        UPDATE merchant_menu_meta SET stock=6 WHERE menu_id=1;
        INSERT INTO native_api_tokens VALUES(77,102,'merchant',NULL,NULL,SHA2('merchant-two-token',256),
            'Test','android_native',NOW(),NOW(),DATE_ADD(NOW(),INTERVAL 1 DAY),NULL)""")
    tokens['other-merchant'] = 'merchant-two-token'
    data = {
        'driver_id': 2,
        'delivery': {'lat': -.92, 'lng': 119.92, 'address': 'Antar Food Multi'},
        'stores': [
            {'restaurant_id': 112, 'items': [{'id': 4, 'qty': 1}]},
            {'restaurant_id': 111, 'items': [
                {'id': 1, 'qty': 2, 'selected_options': [{'type': 'bundle_topping', 'name': 'Keju'}]}]},
        ],
    }

    def group(action, actor='customer', **payload):
        return request('food_group_trip.php', {'action': action, **payload}, actor=actor)

    def ok(result, key='trip'):
        status, body = result
        assert status == 200 and body.get('success'), result
        return body.get(key)

    def offer(service='transfood'):
        data['service'] = service
        quote = ok(group('quote', **data), 'quote')
        assert [s['restaurant_id'] for s in quote['stores']] == [111, 112], quote
        assert quote['food_total'] > 0 and quote['delivery_fee'] > 0
        assert quote['total'] == quote['food_total'] + quote['delivery_fee']
        body = dict(data, request_key=str(uuid4()), fingerprint=quote['fingerprint'])
        row = ok(group('create', **body))
        assert row['service'] == service and ok(group('create', **body))['id'] == row['id']
        return row['id']

    def merchant(order, outlet, action, actor):
        return request('updateMerchantOrder.php', {
            'order_id': order, 'restaurant_id': outlet, 'status': action, 'cook_minutes': 12,
        }, actor=actor)

    group_id = offer()
    assert group('get', 'other-customer', id=group_id)[0] == 404
    assert group('accept', 'other-driver', id=group_id)[0] == 404
    assert db(f"SELECT COUNT(*) FROM orders WHERE order_id='{group_id}'") == '0'
    assigned = ok(group('accept', 'driver', id=group_id))
    assert assigned['state'] == 'driver_accepted'
    assert db(f"SELECT COUNT(*) FROM food_group_pickups WHERE trip_id='{group_id}'") == '2'
    assert db("SELECT stock FROM merchant_menu_meta WHERE menu_id=1") == '4'
    assert ok(group('accept', 'driver', id=group_id))['state'] == 'driver_accepted'
    parent_id = int(db(f"SELECT order_db_id FROM food_group_trips WHERE id='{group_id}'"))
    assert request('driverArrivedPickup.php', {'id': parent_id, 'order_id': parent_id}, actor='driver')[0] == 409
    for outlet, store, actor in zip([111, 112], assigned['stores'], ['merchant', 'other-merchant']):
        incoming = ok(request('getMerchantOrders.php?outlets=all&scope=incoming', actor=actor), 'orders')
        assert any(row['order_id'] == store['order_id'] and row['status'] == 'pending' for row in incoming), incoming
        ok(merchant(store['order_id'], outlet, 'merchant_accepted', actor), 'merchant_status')
        ok(merchant(store['order_id'], outlet, 'ready', actor), 'merchant_status')

    def nearby(action, sequence, lat, lng):
        return group(action, 'driver', id=group_id, sequence=sequence, driver_lat=lat, driver_lng=lng)

    assert nearby('arrive_store', 2, -.915, 119.91)[0] == 409
    assert nearby('arrive_store', 1, -.93, 119.93)[0] == 409
    assert ok(nearby('arrive_store', 1, -.9, 119.9))['state'] == 'arrived_pickup'
    assert ok(nearby('pick_store', 1, -.9, 119.9))['state'] == 'arrived_pickup'
    assert group('cancel', id=group_id)[0] == 409
    ok(nearby('arrive_store', 2, -.915, 119.91))
    assert ok(nearby('pick_store', 2, -.915, 119.91))['state'] == 'on_delivery'
    assert ok(nearby('arrive_delivery', 0, -.92, 119.92))['state'] == 'arrived_delivery'
    assert group('finish', 'driver', id=group_id)[0] == 409
    assert ok(group('received', id=group_id))['customer_received']
    assert ok(group('finish', 'driver', id=group_id))['state'] == 'finished'
    assert ok(group('finish', 'driver', id=group_id))['state'] == 'finished'
    assert db(f"SELECT COUNT(*) FROM driver_transaction_receipts WHERE order_id={parent_id}") == '1'
    assert db(f"SELECT COUNT(*) FROM driver_order_fee_holds WHERE order_id={parent_id} AND state='consumed'") == '1'
    print('PASS grouped TransFood: one chosen driver, two merchants, ordered GPS pickups, one cash receipt')

    group_id = offer('trans_simpel')
    before = db("SELECT balance FROM users WHERE id=2")
    ok(group('accept', 'driver', id=group_id))
    db(f"UPDATE food_group_trips SET expires_at=NOW()-INTERVAL 1 SECOND WHERE id='{group_id}'")
    assert ok(group('get', id=group_id))['state'] == 'cancelled'
    assert db("SELECT stock FROM merchant_menu_meta WHERE menu_id=1") == '4'
    assert db("SELECT balance FROM users WHERE id=2") == before
    assert db("SELECT is_busy FROM driver_profiles WHERE user_id=2") == '0'
    group_id = offer()
    db(f"UPDATE food_group_trips SET expires_at=NOW()-INTERVAL 1 SECOND WHERE id='{group_id}'")
    assert ok(group('get', id=group_id))['state'] == 'expired'
    assert group('accept', 'driver', id=group_id)[0] == 409
    print('PASS grouped expiry releases stock and driver fee hold; an expired offer cannot be accepted')
