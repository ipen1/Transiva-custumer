from uuid import uuid4
from hashlib import sha256
from pathlib import Path
import json


def verify_grouped_food(request, db, tokens):
    db("""UPDATE orders SET status='finished' WHERE driver='anna_private';
        UPDATE pickup_orders SET status='finished' WHERE driver_username='anna_private';
        UPDATE driver_profiles SET is_online=1,is_busy=0,last_location_at=NOW(),latitude=-.9,longitude=119.9 WHERE user_id=2;
        UPDATE users SET balance=90000 WHERE id=2;
        UPDATE food_restaurants SET is_open=1,latitude=-.915 WHERE id=112;
        UPDATE food_restaurants SET is_open=1 WHERE id=111;
        UPDATE merchant_menu_meta SET stock=6 WHERE menu_id=1;
        INSERT INTO native_api_tokens (id,user_id,app_scope,device_id,device_uuid_hash,token_hash,device_name,platform,created_at,last_used_at,expires_at,revoked_at) VALUES(77,102,'merchant',NULL,NULL,SHA2('merchant-two-token',256),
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
        assert [s['restaurant_id'] for s in quote['stores']] == sorted(s['restaurant_id'] for s in data['stores']), quote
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
    feedback_group = group_id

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

    db("""UPDATE food_restaurants SET latitude=-.916,longitude=119.914,is_open=1 WHERE id=113;
        DELETE FROM merchant_operations WHERE restaurant_id=113;
        INSERT INTO users(id,username,name,role,restaurant_id) VALUES(104,'m4','M4','merchant',114);
        INSERT INTO food_restaurants(id,name,latitude,longitude,is_open) VALUES(114,'Toko Empat',-.917,119.917,1);
        INSERT INTO merchant_account_meta(user_id,is_verified) VALUES(104,1);
        INSERT INTO food_menus(id,restaurant_id,name,price,is_active) VALUES(16,113,'Nasi',9000,1),(17,114,'Mie',14000,1);
        INSERT INTO merchant_menu_meta(menu_id,restaurant_id,track_stock,stock) VALUES(16,113,1,2),(17,114,1,2);
        INSERT INTO native_api_tokens (id,user_id,app_scope,device_id,device_uuid_hash,token_hash,device_name,platform,created_at,last_used_at,expires_at,revoked_at) VALUES(78,103,'merchant',NULL,NULL,SHA2('merchant-three-token',256),
            'Test','android_native',NOW(),NOW(),DATE_ADD(NOW(),INTERVAL 1 DAY),NULL),
            (79,104,'merchant',NULL,NULL,SHA2('merchant-four-token',256),
            'Test','android_native',NOW(),NOW(),DATE_ADD(NOW(),INTERVAL 1 DAY),NULL)""")
    tokens['third-merchant']='merchant-three-token'
    tokens['fourth-merchant']='merchant-four-token'
    data['stores'].append({'restaurant_id': 113, 'items': [{'id':16,'qty':1}]})
    group_id = offer()
    assert len(ok(group('accept','driver',id=group_id))['stores']) == 3
    assert ok(group('cancel',id=group_id))['state'] == 'cancelled'
    assert db("SELECT stock FROM merchant_menu_meta WHERE menu_id=16") == '2'
    print('PASS three-store quote, acceptance and reservation rollback')

    data['stores'].append({'restaurant_id': 114, 'items': [{'id':17,'qty':1}]})
    coords="119.920000,-0.920000;119.900000,-0.900000;119.910000,-0.915000;119.914000,-0.916000;119.917000,-0.917000;119.920000,-0.920000"
    matrix_cache=Path("tmp/transiva_food_matrix_"+sha256(coords.encode()).hexdigest()+".json")
    matrix_cache.write_text(json.dumps({'code':'Ok',
        'durations':[[abs(j-i)*240 for j in range(6)] for i in range(6)],
        'distances':[[abs(j-i)*1200 for j in range(6)] for i in range(6)]}))
    try:
        comparison=ok(group('compare',**dict(data,driver_id=0)),'comparison')
        assert comparison['group']['fee'] > 0 and comparison['split']['road_minutes'] > 0
        assert comparison['group']['driver_selected'] is False
    finally:
        matrix_cache.unlink()
    print('PASS indicative road price comparison for one driver and separate deliveries')

    group_id = offer()
    assigned = ok(group('accept','driver',id=group_id))
    assert len(assigned['stores']) == 4
    for outlet, store, actor in zip([111,112,113,114],assigned['stores'],['merchant','other-merchant','third-merchant','fourth-merchant']):
        ok(merchant(store['order_id'],outlet,'merchant_accepted',actor),'merchant_status')
        ok(merchant(store['order_id'],outlet,'ready',actor),'merchant_status')
    ok(nearby('arrive_store',1,-.9,119.9))
    ok(nearby('pick_store',1,-.9,119.9))
    reported=ok(group('report_issue','driver',id=group_id,reason='Toko kedua tidak dapat memenuhi pesanan.'))
    case_id=int(reported['issue']['id'])
    assert int(ok(group('report_issue',id=group_id,reason='Toko kedua tidak dapat memenuhi pesanan.'))['issue']['id']) == case_id
    endpoint='admin_food_group_recovery.php'
    adjustment=dict(action='resolve',id=group_id,case_id=case_id,decision='skip_store',sequence=2,
                    expected_total=assigned['total']-assigned['stores'][1]['store_total'],
                    customer_agreed=True,verified_unpaid_store=True,resolution='Customer setuju tanpa pesanan toko kedua dan total baru.')
    assert request(endpoint,adjustment,actor='customer')[0] == 403
    assert request(endpoint,dict(adjustment,expected_total=1),actor='admin')[0] == 409
    revised=ok(request(endpoint,adjustment,actor='admin'))
    assert revised['total'] == adjustment['expected_total'] and revised['estimate_revised']
    assert revised['stores'][1]['skipped'] and revised['state'] == 'arrived_pickup'
    assert ok(request(endpoint,adjustment,actor='admin'))['total'] == revised['total']
    assert nearby('arrive_store',2,-.915,119.91)[0] == 404
    ok(nearby('arrive_store',3,-.916,119.914))
    ok(nearby('pick_store',3,-.916,119.914))
    ok(nearby('arrive_store',4,-.917,119.917))
    assert ok(nearby('pick_store',4,-.917,119.917))['state'] == 'on_delivery'
    ok(nearby('arrive_delivery',0,-.92,119.92))
    handover=ok(group('report_issue','driver',id=group_id,reason='Customer perlu bantuan konfirmasi penerimaan.'))
    assert int(handover['issue']['id']) != case_id
    confirmation=dict(action='resolve',id=group_id,case_id=int(handover['issue']['id']),decision='confirm_delivery',
                      expected_total=revised['total'],resolution='Bukti serah terima dan pembayaran tunai terverifikasi.')
    assert request(endpoint,confirmation,actor='admin')[0] == 409
    assert ok(request(endpoint,dict(confirmation,verified_handover=True),actor='admin'))['customer_received']
    assert ok(group('finish','driver',id=group_id))['state'] == 'finished'
    parent=int(db(f"SELECT order_db_id FROM food_group_trips WHERE id='{group_id}'"))
    assert int(db(f"SELECT price FROM orders WHERE id={parent}")) == revised['total']
    assert db(f"SELECT COUNT(*) FROM driver_transaction_receipts WHERE order_id={parent}") == '1'
    assert db(f"SELECT COUNT(*) FROM orders WHERE order_id='{assigned['stores'][1]['order_id']}' AND status='cancelled'") == '1'
    print('PASS four stores, audited skipped outlet, revised hold, verified handover and one receipt')

    feedback = ok(group('get', id=feedback_group))['feedback_order_id']
    assert feedback == feedback_group
    assert request('customer_tip_driver.php', {'order_id': feedback, 'action': 'status'}, actor='other-customer')[0] == 404
    customer_id = int(db(f"SELECT customer_id FROM food_group_trips WHERE id='{feedback_group}'"))
    original_balance = int(db(f'SELECT COALESCE(balance,0) FROM users WHERE id={customer_id}'))
    db(f'UPDATE users SET balance=1999 WHERE id={customer_id}')
    status, feedback_state = request('customer_tip_driver.php', {'order_id': feedback, 'action': 'status'})
    assert status == 200 and feedback_state['driver']['name'] == 'Anna Kurir' and not feedback_state['can_tip'], feedback_state
    assert request('customer_tip_driver.php', {'order_id': feedback, 'amount': 2000})[0] == 409
    status, review = request('customer_food_order_review.php', {'order_id': feedback, 'driver': {'rating': 5}})
    assert status == 200 and review['driver_saved'], review

    db(f'UPDATE users SET balance=5000 WHERE id={customer_id}')
    driver_before = int(db('SELECT balance FROM users WHERE id=2'))
    tip = {'order_id': feedback, 'amount': 2000}
    status, eligible = request('customer_tip_driver.php', {'order_id': feedback, 'action': 'status'})
    assert status == 200 and eligible['can_tip'] and eligible['customer_rating'] == 5, eligible
    status, sent = request('customer_tip_driver.php', tip)
    assert status == 200 and sent['tip_amount'] == 2000 and sent['customer_balance'] == 3000, sent
    status, replayed = request('customer_tip_driver.php', tip)
    assert status == 200 and replayed['replayed'] and replayed['customer_balance'] == 3000, replayed
    assert int(db('SELECT balance FROM users WHERE id=2')) == driver_before + 2000
    assert db(f"SELECT COUNT(*) FROM wallet_transactions WHERE type='driver_tip_sent' AND reference='TIP-orders-{feedback}'") == '1'
    db(f'UPDATE users SET balance={original_balance} WHERE id={customer_id}')
    print('PASS driver profile, rating, TransPay minimum, customer ownership, and one tip debit/credit')
