import json, urllib.parse, urllib.request, urllib.error, subprocess
import hashlib, hmac
from pathlib import Path
from concurrent.futures import ThreadPoolExecutor
import os

uuid='11111111-1111-4111-8111-111111111111'
tokens={'merchant':'merchant-fixture-token','admin':'admin-fixture-token','customer':'customer-fixture-token','driver':'driver-fixture-token','other-driver':'other-driver-token','other-customer':'other-customer-token'}
origin={'lat':-.9,'lng':119.9}
def request(file, body=None, actor='customer', headers=None):
    h={'Content-Type':'application/json','X-App-Scope':actor.split('-')[-1],'X-Device-UUID':uuid}
    if actor: h['Authorization']='Bearer '+tokens[actor]
    if headers: h.update(headers)
    req=urllib.request.Request('http://127.0.0.1:18349/'+file,None if body is None else json.dumps(body).encode(),h)
    try:
        r=urllib.request.urlopen(req,timeout=12)
    except urllib.error.HTTPError as err:
        r=err
    raw=r.read()
    try:
        return r.status,json.loads(raw)
    except ValueError:
        raise AssertionError((r.status, raw[:900]))

def action(kind,id='',actor='customer',**attrs):
    return request('transsend_contact.php',dict(action=kind,contact_id=id,**attrs),actor)

def driver_list(actor='driver'):
    code,data=action('list',actor=actor)
    assert code==200,data
    return data['contacts']

def db(sql):
    client=os.environ["TRANSIVA_TEST_MYSQL"]
    return subprocess.check_output([client,'--no-defaults','-h127.0.0.1','--port='+os.environ.get('TRANSIVA_TEST_DB_PORT','3306'),'-uroot','-NB','courier_test','-e',sql],text=True).strip()





location={**origin,'service':'trans_simpel'}
# The driver's app is closed, with no lease and no fresh GPS update.
db("UPDATE driver_profiles SET last_location_at=DATE_SUB(NOW(),INTERVAL 30 MINUTE) WHERE user_id=2")
assert db("SELECT COUNT(*) FROM trans_simpel_driver_presence WHERE driver_id=2") == '0'

def directory_driver_state():
    code, result = request('customer_transsend_couriers.php',
        {**location, 'queue_capable': True, 'refresh_ids': [2]})
    assert code == 200 and len(result['states']) == 1, result
    return result['states'][0]['driver_state']

assert directory_driver_state() == 'idle'
db("UPDATE driver_profiles SET is_online=0 WHERE user_id=2")
assert directory_driver_state() == 'unavailable'
db("UPDATE driver_profiles SET is_online=1 WHERE user_id=2")
db("UPDATE native_api_tokens SET revoked_at=NOW() WHERE id=2")
assert directory_driver_state() == 'unavailable'
assert action('invite', driver_id=2, **location)[0] == 409
db("UPDATE native_api_tokens SET revoked_at=NULL WHERE id=2")
assert directory_driver_state() == 'idle'
print('PASS online Driver with owned FCM remains available without an app lease or fresh GPS')
a={'lat':-.9,'lng':119.9,'address':'Jemput'}
b={'lat':-.92,'lng':119.92,'address':'Antar'}
def invite(brief):
    return action('invite',driver_id=2,**location,tiva=brief)
def route(gid,act,actor='customer',**options):
    return request('trans_simpel.php',{'action':act,'contact_id':gid,**options},actor)
food={'key':'4db0d75e-3164-4d14-8782-e7e7e71a9df0','kind':'food','restaurant_id':111,'menu_id':1,'quantity':2,'delivery':b,'topping':'Keju'}
db("INSERT INTO food_menus(id,restaurant_id,name,price,is_active) VALUES (5,111,'Es Teh',8000,1)")
db("""INSERT INTO merchant_menu_meta(menu_id,restaurant_id,track_stock,stock,options_json) VALUES (5,111,1,3,'[{"type":"variant","label":"Ukuran","items":[{"name":"Besar","price":2000}]},{"type":"topping","label":"Ekstra","items":[{"name":"Lemon","price":1000}]}]')""")
multi={**food,'food_items':[{'id':1,'qty':2,'selected_options':[{'type':'bundle_topping','name':'Keju'}]},
        {'id':5,'qty':1,'selected_options':[{'type':'variant','name':'Besar'},{'type':'topping','name':'Lemon'}]}]}
assert invite({**multi,'food_items':multi['food_items']+[{'id':1,'qty':3,'selected_options':multi['food_items'][0]['selected_options']}]})[0]==409
assert invite({**multi,'food_items':[{'id':5,'qty':1,'selected_options':[{'type':'variant','name':'Palsu'}]}]})[0]==422
db("UPDATE food_restaurants SET banner='uploads/restaurants/rosto.png' WHERE id=111")
code,catalog=request('tiva_simpel_catalog.php',origin)
assert code==200 and catalog['stores'][0]['image']=='uploads/restaurants/rosto.png',(code,catalog)
code,catalog=request('tiva_simpel_catalog.php',{**origin,'restaurant_id':111})
assert code==200 and all(m['image'] and m['price']>0 for m in catalog['menus']),(code,catalog)
print('PASS restaurant photo and menu photo/price are returned for Tiva')
preview={'restaurant_id':111,'food_items':multi['food_items'],'origin':{**origin,'address':'Sekitar'},
         'delivery':b}
before_preview=db("SELECT COUNT(*) FROM orders")
code,estimate=request('create_food_order.php',{'quote_only':True,'tiva_preview':preview})
assert code==200 and estimate.get('success'),(code,estimate)
totals=estimate['quote']
assert totals['food_total']>0 and totals['delivery_fee']>0 and totals['total']==totals['food_total']+totals['delivery_fee']
assert db("SELECT COUNT(*) FROM orders")==before_preview
code,blocked=request('create_food_order.php',{'id':'invalid-prequote-write','tiva_preview':preview})
assert code==422 and not blocked.get('success'),(code,blocked)
code,invalid=request('create_food_order.php',{'quote_only':True,'tiva_preview':{**preview,'food_items':[]}})
assert code==422 and not invalid.get('success'),(code,invalid)
print('PASS Tiva pre-contact draft quotes server subtotal/fee/total and cannot create an order')
status,g=invite(multi)
assert status==200,(status,g)
gid=g['contact']['id']
assert db("SELECT COUNT(*) FROM merchant_order_lookup")=='0'
code,contacts=action('list',actor='driver')
assert any(x['id']==gid and x['state']=='pending' and x['service']=='trans_simpel' for x in contacts['contacts']),contacts
assert db(f"""SELECT COUNT(*) FROM order_notification_outbox
    WHERE event_key='transsend-contact:{gid}:requested'
    AND JSON_UNQUOTE(JSON_EXTRACT(payload_json,'$.data.target_user_id'))='2'
    AND JSON_UNQUOTE(JSON_EXTRACT(payload_json,'$.data.target_app_scope'))='driver'""") == '1'
db("UPDATE driver_profiles SET last_location_at=NOW() WHERE user_id=2")
assert action('accept',gid,actor='driver')[0]==200
assert route(gid,'quote')[0]==409
checkout={'tiva_contact_id':gid,'revision':1,'payment_method':'cash'}
code,q=request('create_food_order.php',{**checkout,'quote_only':True})
assert code==200 and isinstance(q.get('route',{}).get('total'),int),(code,q)
total=q['route']['total']
assert total>=40000,total
assert total==totals['total'] and q['quote']['delivery_fee']==totals['delivery_fee'],q
code,o=request('create_food_order.php',{**checkout,'id':'tiva-food-case','total':total})
assert code==200 and o.get('status')=='driver_accepted',(code,o)
assert db("SELECT COUNT(*) FROM merchant_order_lookup")=='1'
assert db("SELECT COUNT(*) FROM order_notification_outbox WHERE event_key LIKE 'food:%:merchant:%'")=='1'
items=db("SELECT JSON_UNQUOTE(JSON_EXTRACT(note,'$.items[0].selected_options[0].name')) FROM orders WHERE id="+str(o['order_db_id']))
assert items=='Keju',items
assert db("SELECT JSON_UNQUOTE(JSON_EXTRACT(note,'$.items[1].selected_options[1].name')) FROM orders WHERE id="+str(o['order_db_id']))=='Lemon'
assert db("SELECT stock FROM merchant_menu_meta WHERE menu_id=5")=='2'
print('PASS selected driver, real TransFood menu and topping, combined total and merchant publication')

# V5: use the actual linked Trans Simpel food order, not an independent regular order.
fare_key=o['order_id']
fare_id=int(o['order_db_id'])
old_total=int(db(f"SELECT price FROM orders WHERE id={fare_id}"))
old_fee=int(db(f"SELECT JSON_EXTRACT(note,'$.delivery_fee') FROM orders WHERE id={fare_id}"))
old_food=int(db(f"SELECT JSON_EXTRACT(note,'$.food_total') FROM orders WHERE id={fare_id}"))
far=dict(source='orders',order_id=fare_key,point='delivery',latitude=-.94,longitude=119.94,address='Tujuan 8 km')
http,change=request('driver_propose_location.php',far,actor='driver')
assert http==200 and change['success'] and not change['applied'],(http,change)
assert change['requested_price']>old_total
assert int(db(f"SELECT price FROM orders WHERE id={fare_id}"))==old_total
code,state=route(gid,'get')
assert code==200 and state['route']['location_proposal']['new_km']==8,(code,state)
decision=dict(source='orders',order_id=fare_key,location_request_id=change['location_request_id'],expected_price=change['requested_price'])
assert request('customer_order_action.php',{**decision,'action':'reject_price'},actor='other-customer')[0]==404
assert request('customer_order_action.php',{**decision,'action':'reject_price'})[0]==200
assert int(db(f"SELECT price FROM orders WHERE id={fare_id}"))==old_total
http,change=request('driver_propose_location.php',far,actor='driver')
assert http==200 and not change['applied'],(http,change)
decision.update(location_request_id=change['location_request_id'],expected_price=change['requested_price'])
http,approved=request('customer_order_action.php',{**decision,'action':'approve_price'})
assert http==200 and approved['success'],(http,approved)
assert int(db(f"SELECT price FROM orders WHERE id={fare_id}"))==change['requested_price']
assert int(db(f"SELECT JSON_EXTRACT(note,'$.delivery_fee') FROM orders WHERE id={fare_id}"))==old_fee+change['requested_price']-old_total
assert int(db(f"SELECT JSON_EXTRACT(note,'$.food_total') FROM orders WHERE id={fare_id}"))==old_food
assert db(f"SELECT status FROM orders WHERE id={fare_id}")=='driver_accepted'
for actor in ('customer','driver'):
    http,state=route(gid,'get',actor=actor)
    assert http==200 and state['route']['total']==change['requested_price'] and state['route']['distance_km']==8,(actor,state)
assert request('customer_order_action.php',{**decision,'action':'approve_price'})[0]==409
print('PASS V5 linked food fare reprices only on consent; merchant subtotal and trip phase preserved')

code,plan=request('tiva_simpel_food_plan.php',{'origin':{**origin,'address':'Sekitar'},
    'delivery':b,'restaurant_ids':[112,111]})
assert code==200 and [stop['id'] for stop in plan['stops']]==[111],(code,plan)
assert plan['unavailable_ids']==[112],plan
eta=plan['delivery_estimate']
assert eta['travel_max']>=eta['travel_min']>0 and eta['basis'] in ('road_route','straight_line_estimate'),eta
db("UPDATE food_restaurants SET is_open=1 WHERE id=112")
code, plan=request('tiva_simpel_food_plan.php',{'origin':{**origin,'address':'Sekitar'},
    'delivery':b,'restaurant_ids':[112,111,111]})
db("UPDATE food_restaurants SET is_open=0 WHERE id=112")
assert code==200 and [stop['id'] for stop in plan['stops']]==[111,112],(code,plan)

code, alternatives=request('customer_transsend_couriers.php',{**origin,
    'service':'trans_simpel','idle_only':True,'exclude_driver_id':2})
assert code==200,(code,alternatives)
assert all(item['id']!=2 and item['driver_state']=='idle' for item in alternatives['couriers']),alternatives
print('PASS food route estimates skip closed stores and suggestions exclude the previous driver')

db("UPDATE orders SET status='finished' WHERE id="+str(o['order_db_id'])+"; UPDATE driver_profiles SET is_busy=0 WHERE user_id=2")
normal={'id':'normal-food-case','restaurant_id':111,'items':[{'id':1,'qty':1,'selected_options':[{'type':'bundle_topping','name':'Keju'}]}],'payment_method':'cash'}
code,n=request('create_food_order.php',normal)
assert code==200 and n.get('status')=='offered',(code,n)
nid=n['order_db_id']
assert db("SELECT COUNT(*) FROM merchant_order_lookup WHERE order_db_id="+str(nid))=='0'
code,incoming=request('getMerchantOrders.php?outlets=all&scope=incoming',actor='merchant')
assert code==200 and incoming.get('scope')=='incoming' and len(incoming['orders'])<=3,(code,incoming)
assert all(int(x['id'])!=nid for x in incoming['orders'])
code,mer=request('getMerchantOrders.php?scope=active',actor='merchant')
assert code==200 and all(int(x['id'])!=nid for x in mer.get('orders',[])),(code,mer)
assert db("SELECT COUNT(*) FROM order_notification_outbox WHERE event_key LIKE 'food:%:merchant:%'")=='1'
db("UPDATE orders SET status='finished' WHERE id="+str(o['order_db_id'])+"; UPDATE driver_profiles SET is_busy=0 WHERE user_id=2")
status,search=request('customer_food_order_status.php',{'order_id':n['order_id']})
assert status==200 and search.get('status')=='offered',(status,search)
status,search=request('check_order_status.php',{'order_id':n['order_id']})
assert status==200 and search.get('success') and search.get('status')=='offered',(status,search)
assert int(db("SELECT COUNT(*) FROM driver_dispatch_offers WHERE order_id="+str(nid)+" AND driver_username='anna_private' AND outcome='offered'"))==1
code,r=request('driver_accept_order_native.php',{'id':nid,'source':'orders'},actor='driver')
assert code==200 and r.get('success'),(code,r)
assert db("SELECT COUNT(*) FROM merchant_order_lookup WHERE order_db_id="+str(nid))=='1'
code,mer=request('getMerchantOrders.php?scope=active',actor='merchant')
received=[x for x in mer.get('orders',[]) if int(x['id'])==nid]
assert code==200 and received and received[0]['status']=='pending' and received[0]['merchant_response_epoch']>0,(code,mer)
code,incoming=request('getMerchantOrders.php?outlets=all&scope=incoming',actor='merchant')
assert code==200 and incoming.get('scope')=='incoming' and len(incoming['orders'])<=3,(code,incoming)
assert any(int(x['id'])==nid and x['status']=='pending' for x in incoming['orders'])
assert request('getMerchantOrders.php?outlets=all&scope=incoming&outlet_id=112',actor='merchant')[0]==403
db("INSERT INTO native_api_tokens (id,user_id,app_scope,device_id,device_uuid_hash,token_hash,device_name,platform,created_at,last_used_at,expires_at,revoked_at) VALUES (29,102,'merchant',NULL,NULL,SHA2('second-merchant-fixture-token',256),'Test','android_native',NOW(),NOW(),DATE_ADD(NOW(),INTERVAL 1 DAY),NULL)")
tokens['other-merchant']='second-merchant-fixture-token'
code,other=request('getMerchantOrders.php?outlets=all&scope=incoming',actor='other-merchant')
assert code==200 and all(int(row['id'])!=nid for row in other['orders']),(code,other)
card=next(row for row in incoming['orders'] if int(row['id'])==nid)
assert card['restaurant_id']==111 and card['items'][0]['selected_options'][0]['name']=='Keju',card
print('PASS incoming cards use the correct branch, include toppings, and exclude unrelated merchants')

http,arrived=request('driverArrivedPickup.php',{'id':nid,'driver_lat':a['lat'],'driver_lng':a['lng']},actor='driver')
assert http==200 and arrived.get('success'),(http,arrived)
assert db(f"SELECT COUNT(*) FROM smart_waiting_sessions WHERE source='orders' AND order_id={nid}")== '0'
# Simulate a pickup session created by the old release. The first six minutes are pre-acceptance.
db(f"INSERT INTO smart_waiting_sessions(source,order_id,point_key,label,started_at,free_seconds,rate_per_minute) VALUES('orders',{nid},'pickup','Penjemputan',UNIX_TIMESTAMP()-360,300,500)")
code,tracking=request('check_order_status.php',{'order_id':n['order_id']})
assert code==200 and tracking.get('success') and tracking['order']['smart_waiting']['active'] is None,(code,tracking)
db(f"DELETE FROM smart_waiting_sessions WHERE source='orders' AND order_id={nid}")
_,early=request('driverStartDelivery.php',{'id':nid},actor='driver')
assert not early.get('success'),early
import base64
from urllib.parse import quote
room=db(f"SELECT room_id FROM orders WHERE id={nid}")
assert room.startswith('ROOM-'),room
media_name=f'customer_{room}_20261122_120000_deadbeef.png'
photo_file=Path(__file__).parent/'web/uploads/chat/preview'/media_name
photo_file.parent.mkdir(parents=True,exist_ok=True)
photo=base64.b64decode('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+/bqkAAAAASUVORK5CYII=')
photo_file.write_bytes(photo)
relative='view_chat_image.php?file='+quote('preview/'+media_name,safe='')
head={'X-App-Scope':'driver','Authorization':'Bearer '+tokens['driver'],'X-Device-UUID':uuid}
with urllib.request.urlopen(urllib.request.Request('http://127.0.0.1:18349/'+relative,headers=head),timeout=10) as r:
    assert r.getheader('Content-Type')=='image/png' and r.read()==photo
code,denied=request(relative,actor='other-driver')
assert code in (403,404) and not denied['success'],(code,denied)
print('PASS protected photo endpoint serves the active driver only')
status,decision=request('updateMerchantOrder.php',{'id':nid,'restaurant_id':111,'status':'merchant_accepted'},actor='merchant')
assert status==200 and decision.get('success') and decision.get('global_status')=='arrived_pickup',(status,decision)
code,incoming=request('getMerchantOrders.php?outlets=all&scope=incoming',actor='merchant')
assert code==200 and incoming.get('scope')=='incoming' and len(incoming['orders'])<=3,(code,incoming)
assert all(int(x['id'])!=nid for x in incoming['orders'])
code,tracking=request('check_order_status.php',{'order_id':n['order_id']})
assert code==200 and tracking.get('success') and tracking['order']['smart_waiting']['active']['elapsed_seconds']<10,tracking
assert db(f"SELECT COUNT(*) FROM smart_waiting_sessions WHERE source='orders' AND order_id={nid}")=='1'
db(f"UPDATE smart_waiting_sessions SET started_at=UNIX_TIMESTAMP()-360 WHERE source='orders' AND order_id={nid}")
code,tracking=request('check_order_status.php',{'order_id':n['order_id']})
assert tracking['order']['smart_waiting']['total_fee']==0,tracking
print('PASS pickup waiting ignores pre-acceptance time including older sessions')
http,ready=request('updateMerchantOrder.php',{'id':nid,'restaurant_id':111,'status':'ready'},actor='merchant')
assert http==200 and ready.get('success'),(http,ready)
http,started=request('driverStartDelivery.php',{'id':nid},actor='driver')
assert http==200 and started.get('success'),(http,started)
# The driver who received the dispatch can replay the same diagnostic receipt safely.
import hashlib, hmac
import time
offer_token=db(f"SELECT action_token FROM driver_dispatch_offers WHERE source_table='orders' AND order_id={nid} AND driver_username='anna_private' ORDER BY id DESC LIMIT 1")
assert offer_token
receipt={'source':'orders','order_id':str(nid),'event':'offer_shown',
    'key':hashlib.sha256(offer_token.encode()).hexdigest(),'client_at_ms':int(time.time()*1000),
    'device_context':'wifi.open.front','remaining_ms':5000}
assert request('driver_order_timeline_receipt.php',receipt,actor='other-driver')[0]==404
assert request('driver_order_timeline_receipt.php',receipt,actor='driver')[0]==200
assert request('driver_order_timeline_receipt.php',receipt,actor='driver')[0]==200
assert db(f"SELECT COUNT(*) FROM driver_order_timeline_receipts WHERE order_id={nid}")=='1'
print('PASS order diagnostics are isolated by driver and record one receipt per event')
print('PASS real driver dispatch, merchant visibility gate, one-tap acceptance, pickup/merchant status isolation')
db("UPDATE orders SET status='finished' WHERE id="+str(nid)+"; UPDATE driver_profiles SET is_busy=0 WHERE user_id=2")
for number,kind,service in [(1,'ride','Transbike'),(2,'shop','TransShop')]:
    draft={'key':'4db0d75e-3164-4d14-8782-e7e7e71a9df'+str(number),'kind':kind,'pickup':a,'delivery':b,'detail':'Roti'}
    preview_payload=dict(origin=origin,pickup=a,delivery=b,kind=kind)
    assert route('','preview_route',actor='driver',**preview_payload)[0]==403
    count=db("SELECT COUNT(*) FROM transsend_contacts")
    code,preview=route('','preview_route',**preview_payload)
    assert code==200 and preview['quote']['total']>0,(code,preview)
    assert db("SELECT COUNT(*) FROM transsend_contacts")==count
    code,g=invite(draft)
    assert code==200,(code,g)
    gid=g['contact']['id']
    if kind == 'ride':
        pending = action('get', gid, actor='driver')[1]['contact']['tiva_brief']['messages']
        assert ['tiva', 'Mau singgah dulu atau langsung ke tujuan?'] in pending
        assert pending.index(['customer', 'Langsung ke tujuan']) < pending.index(['customer', b['address']])
    assert action('active_list',actor='driver')[0]==403
    code,active=action('active_list')
    assert code==200 and active['contacts'][0]['id']==gid and active['contacts'][0]['state']=='pending',(code,active)
    assert action('active_list',actor='other-customer')[1]['contacts']==[]
    assert action('accept',gid,actor='driver')[0]==200
    assert action('active_list')[1]['contacts'][0]['room_id']=='ROOM-'+gid
    revision=1
    if kind=='ride':
        _,r=route(gid,'get')
        initial=r['route']
        assert initial==route(gid,'get',actor='driver')[1]['route']
        v=initial['revision']
        pa={'lat':-.904,'lng':119.903,'address':'Jemput baru'}
        pb={'lat':-.923,'lng':119.923,'address':'Antar baru'}
        assert route(gid,'set',point='pickup',revision=v,previous=initial['pickup'],location=pa)[0]==403
        assert route(gid,'set',actor='driver',point='pickup',revision=v,previous=initial['pickup'],location=pa)[0]==200
        assert route(gid,'set',actor='driver',point='delivery',revision=v,previous=initial['delivery'],location=pb)[0]==200
        assert route(gid,'set',actor='driver',point='pickup',revision=v,previous=initial['pickup'],location=a)[0]==409
        _,r=route(gid,'get')
        latest=r['route']
        assert latest==route(gid,'get',actor='driver')[1]['route']
        assert latest['pickup']==pa and latest['delivery']==pb,latest
        revision=latest['revision']
        print('PASS customer and driver see the same revised coordinates; stale edits fail safely')
    code,q=route(gid,'quote')
    assert code==200,(code,q)
    code,result=route(gid,'order',revision=revision,total=q['route']['total'])
    assert code==200,(code,result)
    assert db("SELECT order_type FROM orders WHERE order_id='"+result['order_id']+"'")==service
    code,active=action('active_list')
    assert code==200,(code,active)
    item=next(o for o in active['orders'] if o['order_id']==result['order_id'])
    assert item['can_cancel'] and item['chat']['room_id']=='ROOM-'+gid,item
    if kind=='ride':
        order_id=result['order_id']
        body={'room_id':'ROOM-'+gid,'order_id':gid,'source':'pickup_orders','message':'Pesan privat lama'}
        official_body={**body,'room_id':'ROOM-'+order_id,'order_id':order_id,'source':'orders'}
        code,sent=request('sendChat.php',official_body)
        assert code==200 and sent.get('success'),(code,sent)
        db(f"UPDATE orders SET driver='budi_private' WHERE order_id='{order_id}'")
        code,reassigned=action('active_list')
        current=next(o for o in reassigned['orders'] if o['order_id']==order_id)
        assert code==200 and current['chat']['order_id']==order_id and current['chat']['source']=='orders',(code,current)
        assert current['previous_chat']['room_id']=='ROOM-'+gid,current
        fresh='getChat.php?order_id='+order_id+'&source=orders&chat_ui=1'
        private='getChat.php?order_id='+gid+'&room_id=ROOM-'+gid+'&source=pickup_orders&chat_ui=1'
        code,fresh_chat=request(fresh,actor='other-driver')
        assert code==200 and not fresh_chat['messages'],(code,fresh_chat)
        assigned_room=fresh_chat['room_id']
        assert assigned_room!=('ROOM-'+gid),fresh_chat
        code,sent=request('sendChat.php',{**official_body,'room_id':assigned_room,'message':'Balasan driver pengganti'},actor='other-driver')
        assert code==200 and sent.get('success'),(code,sent)
        assert request('getChat.php?room_id='+assigned_room,actor='other-driver')[0]==200
        assert request(private,actor='other-driver')[0]==403
        db(f"UPDATE orders SET driver='third_fixture' WHERE order_id='{order_id}'")
        code,fresh_chat=request(fresh)
        assert code==200 and fresh_chat['room_id']!=assigned_room and not fresh_chat['messages'],(code,fresh_chat)
        assert request('getChat.php?room_id='+assigned_room,actor='customer')[0]==404
        code,old_chat=request(private)
        assert code==200 and old_chat['ended'] and any(m['message']=='Pesan privat lama' for m in old_chat['messages']),(code,old_chat)
        assert request('sendChat.php',body)[0]==409
        print('PASS current assignment chat and private read-only history after driver reassignment')
        db(f"UPDATE orders SET driver='anna_private' WHERE order_id='{order_id}'")
    assert action('active_list',actor='other-customer')[1]['orders']==[]
    payload=dict(order_id=result['order_id'],table='orders',trans_simpel_list=True)
    code,denied=request('cancel_order.php',payload,actor='other-customer')
    assert denied['success'] is False,(code,denied)
    if kind=='ride':
        code,cancelled=request('cancel_order.php',payload)
        assert code==200 and cancelled['success'],(code,cancelled)
        assert db("SELECT is_busy FROM driver_profiles WHERE user_id=2")=='0'
        assert all(o['order_id']!=result['order_id'] for o in action('active_list')[1]['orders'])
    else:
        assert q['route']['total']==preview['quote']['total'],(q,preview)
        db("UPDATE orders SET status='on_delivery' WHERE order_id='"+result['order_id']+"'")
        assert not next(o for o in action('active_list')[1]['orders'] if o['order_id']==result['order_id'])['can_cancel']
        assert request('cancel_order.php',payload)[0]==409
        db("UPDATE orders SET status='finished' WHERE order_id='"+result['order_id']+"'; UPDATE driver_profiles SET is_busy=0 WHERE user_id=2")
print('PASS ride and shop pricing previews, active list ownership, and pre-departure cancellation')

stops = [
    {'lat': -.915, 'lng': 119.91, 'address': 'Singgah 1'},
    {'lat': -.916, 'lng': 119.914, 'address': 'Singgah 2'},
    {'lat': -.917, 'lng': 119.917, 'address': 'Singgah 3'},
]
prior_stop_fee = int(db("SELECT stop_fee FROM ride_stop_pricing WHERE service_type='Transbike'"))
db("UPDATE ride_stop_pricing SET stop_fee=1000 WHERE service_type='Transbike'")
three_stop_route = dict(origin=origin, pickup=a, delivery=b, kind='ride', stops=stops)
code, estimate = route('', 'preview_route', **three_stop_route)
assert code == 200, (code, estimate)
quote = estimate['quote']
assert quote['stop_pricing']['stop_count'] == 3
assert quote['stop_pricing']['total_stop_fee'] == 3000
for invalid_route in ({**three_stop_route, 'stops': stops + [b]},
                      {**three_stop_route, 'stops': [a]},
                      {**three_stop_route, 'kind': 'shop'}):
    assert route('', 'preview_route', **invalid_route)[0] == 422
code, invited = invite({'key': '1ed96a5e-3164-4d14-8782-e7e7e71a9df0',
                        'kind': 'ride', 'pickup': a, 'delivery': b, 'stops': stops,
                        'authorized_total': quote['total']})
assert code == 200, (code, invited)
three_stop_contact = invited['contact']['id']
assert action('ack_received', three_stop_contact)[0] == 403
assert action('ack_received', three_stop_contact, actor='other-driver')[0] == 404
assert action('ack_received', three_stop_contact, actor='driver')[0] == 200
assert action('ack_received', three_stop_contact, actor='driver')[0] == 200
assert db(f"SELECT COUNT(*) FROM trans_simpel_push_receipts WHERE contact_id='{three_stop_contact}'") == '1'
assert action('get', three_stop_contact)[1]['contact']['state'] == 'pending'
messages = action('get', three_stop_contact, actor='driver')[1]['contact']['tiva_brief']['messages']
previous = messages.index(['tiva', 'Mau singgah dulu atau langsung ke tujuan?'])
for index, point in enumerate(stops, 1):
    position = messages.index(['customer', f"Singgah {index} · {point['address']}"])
    assert previous < position
    previous = position
assert messages[previous + 1:previous + 3] == [['customer', 'Lanjut ke tujuan'], ['customer', b['address']]]
assert messages.count(['tiva', 'Mau tambah singgah atau lanjut ke tujuan?']) == 2

code, accepted = action('accept', three_stop_contact, actor='driver')
assert code == 200, (code, accepted)
code, booked = route(three_stop_contact, 'get', actor='driver')
assert code == 200 and booked['route']['total'] == quote['total'], (code, booked)
assert booked['route']['stops'] == stops and booked['route']['stop'] == stops[0]
assert [point['address'] for point in booked['route']['ecosystem']['waypoints']] == [point['address'] for point in stops]
three_stop_order = booked['route']['order_id']
cancel = dict(order_id=three_stop_order, table='orders', trans_simpel_list=True)
assert request('cancel_order.php', cancel)[0] == 200
db(f"UPDATE ride_stop_pricing SET stop_fee={prior_stop_fee} WHERE service_type='Transbike'")
print('PASS three stops keep their order and pricing through Driver acceptance; FCM receipt is owner-only and idempotent')

draft={'key':'4db0d75e-3164-4d14-8782-e7e7e71a9df9','kind':'send','pickup':a,'delivery':b,'detail':'Buku kantor'}
code,g=invite(draft)
assert code==200,(code,g)
gid=g['contact']['id']
assert action('accept',gid,actor='driver')[0]==200
assert route(gid,'quote')[0]==409
url='calculatePickupOngkir.php?pickup_lat=-0.9&pickup_lng=119.9&delivery_lat=-0.92&delivery_lng=119.92'
code,direct=request(url)
assert code==200 and direct['success'],(code,direct)
send_stops=[dict(latitude=-.915,longitude=119.91,address='Singgah paket')]
code,q=request(url+'&'+urllib.parse.urlencode(dict(waypoints=json.dumps(send_stops))))
assert code==200 and q['success'] and q['price']>direct['price'],(code,q)
payload={'id':'tiva-send-case','courier_contact_id':gid,'item_name':'Buku kantor','receiver_name':'Customer','receiver_phone':'0811111111',
    'pickup_address':'Jemput','delivery_address':'Antar','pickup_lat':a['lat'],'pickup_lng':a['lng'],'delivery_lat':b['lat'],'delivery_lng':b['lng'],
    'approved_price':q['price'],'payment_method':'cash','package_size':'small','waypoints':send_stops}
code,send=request('create_pickup_order.php',payload)
assert code==200 and send.get('status')=='taken',(code,send)
assert db("SELECT CONCAT(status,':',CHAR_LENGTH(delivery_otp)) FROM pickup_orders WHERE order_id='"+send['order_id']+"'")=='taken:0'
assert db("SELECT COUNT(*) FROM ride_waypoints WHERE order_id='"+send['order_id']+"'")=='1'
room='ROOM-'+gid
phone='Kontak penerima 08 123-456-789'
code,sent=request('sendChat.php',dict(room_id=room,order_id=gid,source='pickup_orders',message=phone))
assert code==200 and sent['chat']['message']==phone and not sent['contact_redacted'],(code,sent)
code,received=request('getChat.php?room_id='+room+'&order_id='+gid+'&source=pickup_orders',actor='driver')
assert code==200 and any(m['message']==phone for m in received['messages']),(code,received)
entry=next(o for o in action('active_list')[1]['orders'] if o['order_id']==send['order_id'])
assert entry['source']=='pickup_orders' and entry['can_cancel'],entry
send_payload=dict(order_id=send['order_id'],table='pickup_orders',trans_simpel_list=True)
code,cancelled=request('cancel_order.php',send_payload)
assert code==200 and cancelled['success'],(code,cancelled)
assert request('cancel_order.php',send_payload)[1]['already_canceled']
assert all(o['order_id']!=send['order_id'] for o in action('active_list')[1]['orders'])
print('PASS Tiva TransSend uses standard package confirmation without OTP')

db("UPDATE driver_profiles SET is_online=0")
code,waiting=request('create_food_order.php',{**normal,'id':'regular-food-redispatch','items':[{'id':5,'qty':1}]})
assert code==200 and waiting.get('status')=='offered',(code,waiting)
wid=waiting['order_db_id']
assert db(f"SELECT COUNT(*) FROM driver_dispatch_offers WHERE order_id={wid} AND source_table='orders'")=='0'
db("UPDATE driver_profiles SET is_online=1,is_busy=0,last_location_at=NOW() WHERE user_id=3")
code,tracking=request('check_order_status.php',{'order_id':waiting['order_id']})
assert code==200 and tracking.get('success'),(code,tracking)
assert db(f"SELECT COUNT(*) FROM driver_dispatch_offers WHERE order_id={wid} AND source_table='orders' AND driver_username='budi_private' AND outcome='offered'")=='1'
print('PASS search-screen heartbeat produces an offer when a driver comes online')
db(f"UPDATE orders SET status='cancelled' WHERE id={wid}")

def run_worker(op):
    return subprocess.check_output([os.environ['TRANSIVA_TEST_PHP'],
        str(Path(__file__).with_name('worker.php')),op],text=True).strip()

db("UPDATE driver_profiles SET is_online=0")
code,waiting=request('create_food_order.php',{**normal,'id':'food-background-expiry','items':[{'id':5,'qty':1}]})
assert code==200 and waiting.get('status')=='offered',(code,waiting)
wid=waiting['order_db_id']
stock=db("SELECT stock FROM merchant_menu_meta WHERE menu_id=5")
db(f"UPDATE orders SET created_at=DATE_SUB(NOW(),INTERVAL 16 MINUTE) WHERE id={wid}")
affected=run_worker('expire')
assert int(affected)>=1,affected
assert db(f"SELECT status FROM orders WHERE id={wid}") in ('canceled','cancelled')
assert int(db("SELECT stock FROM merchant_menu_meta WHERE menu_id=5"))==int(stock)+1
print('PASS background expiry cancels unassigned food after deadline and releases stock')

db("UPDATE driver_profiles SET is_online=0")
code,waiting=request('create_food_order.php',{**normal,'id':'food-background-dispatch','items':[{'id':5,'qty':1}]})
assert code==200 and waiting.get('status')=='offered',(code,waiting)
wid=waiting['order_db_id']
db("UPDATE driver_dispatch_offers SET outcome='expired',expired_at=DATE_SUB(NOW(),INTERVAL 5 SECOND) WHERE driver_username='budi_private' AND outcome='offered'; UPDATE driver_profiles SET is_online=1,is_busy=0,last_location_at=NOW() WHERE user_id=3")
result=json.loads(run_worker('dispatch'))
assert any(x.get('id')==wid and x.get('assigned') for x in result),result
print('PASS server dispatch scan creates offer without customer status request')


# Return the already claimed fixture order to just-before-merchant-acceptance with an expired server clock.
db(f"""UPDATE orders SET status='arrived_pickup',note=JSON_SET(
    JSON_REMOVE(note,'$.merchant_accepted_at','$.merchant_accepted_epoch','$.merchant_preparing_at','$.merchant_ready_at'),
    '$.merchant_status','pending','$.merchant_visible_epoch',UNIX_TIMESTAMP()-301) WHERE id={nid}""")
code,decision=request('updateMerchantOrder.php',{'id':nid,'restaurant_id':111,'status':'merchant_accepted',
    'idempotency_key':'fixture-deadline-late-merchant'},actor='merchant')
assert not decision['success'] and decision['code']=='MERCHANT_RESPONSE_TIMEOUT',(code,decision)
assert db(f"SELECT status FROM orders WHERE id={nid}")=='merchant_rejected'
print('PASS late merchant response is rejected without advancing driver status')

# Independent pickup fixture for direct endpoint correction, stop approval and completion.
db("""INSERT INTO pickup_orders(order_id,user_id,username,driver_username,status,pickup_lat,pickup_lng,
    delivery_lat,delivery_lng,pickup_address,delivery_address,price,distance_km,delivery_otp,payment_method)
    VALUES('PU-LOCATION-TEST',1,'buyer','anna_private','taken',-.9,119.9,-.92,119.92,'A','B',15000,2.5,'','cash')""")
test_order='PU-LOCATION-TEST'
source='pickup_orders'
proposal=dict(order_id=test_order,source=source,point='pickup',latitude=-.904,longitude=119.903,address='Jemput baru')
denied=request('driver_propose_location.php',proposal,actor='other-driver')
assert denied[0]==404,denied
code, response=request('driver_propose_location.php',proposal,actor='driver')
assert code==200 and response['success'] and response['applied'],(code,response)
code, snapshot=request('get_pickup_order_status.php?order_id='+test_order)
assert code==200 and snapshot['order']['location_proposal'] is None,(code,snapshot)
assert abs(float(snapshot['order']['pickup_lat'])+.904)<1e-7
assert int(snapshot['order']['price'])==15000 and snapshot['order']['price_change_status']=='none'
assert db("SELECT state FROM order_location_corrections WHERE point_kind='pickup' ORDER BY id DESC LIMIT 1")=='approved'
code,replay=request('driver_propose_location.php',
    {**proposal,'expected_location':{'lat':-.9,'lng':119.9,'address':'A'}},actor='driver')
assert code==200 and replay['idempotent'],(code,replay)
code, stale=request('driver_propose_location.php',
    {**proposal,'address':'Perubahan basi','expected_location':{'lat':-.9,'lng':119.9,'address':'A'}},actor='driver')
assert code==409,(code,stale)
print('PASS active location edit rejects stale coordinates and safely replays acknowledged changes')
assert db("SELECT COUNT(*) FROM order_location_corrections WHERE point_kind='pickup'")=='1'
code, early_delivery=request('driver_propose_location.php',
    {**proposal,'point':'delivery','latitude':-.92,'longitude':119.92,'address':'Tujuan awal dibetulkan'},actor='driver')
assert code==200 and early_delivery['applied'], (code,early_delivery)
action_body=dict(order_id=test_order,source=source)
pk=int(db("SELECT id FROM pickup_orders WHERE order_id='PU-LOCATION-TEST'"))
def progress(new_status,lat,lng):
    return request('driver_update_unified_status.php',dict(id=pk,source=source,status=new_status,driver_lat=lat,driver_lng=lng),actor='driver')
for state in ['arrived_pickup','on_delivery']:
    code,result=progress(state,-.904,119.903)
    assert code==200 and result['success'],(state,code,result)
code,response=request('driver_propose_location.php',{**proposal,'point':'stop','latitude':-.915,'longitude':119.91,'address':'Singgah'},actor='driver')
assert code==200 and response['success'] and response['applied'] is False,(code,response)
price_before=int(db("SELECT price FROM pickup_orders WHERE order_id='PU-LOCATION-TEST'"))
location_id=int(db("SELECT MAX(id) FROM order_location_corrections"))
code,answer=request('customer_order_action.php',{**action_body,'action':'approve_price','location_request_id':location_id})
assert code==200 and answer['success'],(code,answer)
assert int(db("SELECT price FROM pickup_orders WHERE order_id='PU-LOCATION-TEST'"))>=price_before+3000
correct_delivery={**proposal,'point':'delivery','latitude':-.923,'longitude':119.923,'address':'Tujuan diperbaiki'}
price_after_stop=int(db("SELECT price FROM pickup_orders WHERE order_id='PU-LOCATION-TEST'"))
code,result=request('driver_propose_location.php',correct_delivery,actor='driver')
assert code==200 and result['applied'],(code,result)
assert int(db("SELECT price FROM pickup_orders WHERE order_id='PU-LOCATION-TEST'"))==price_after_stop
assert abs(float(db("SELECT delivery_lat FROM pickup_orders WHERE order_id='PU-LOCATION-TEST'"))+.923)<1e-7
assert progress('arrived_delivery',-.923,119.923)[0]==409
code,result=request('ride_ecosystem_order.php',dict(action='arrive_waypoint',order_id=test_order,source=source,sequence=1,driver_lat=-.915,driver_lng=119.91,manual_waiting=True),actor='driver')
assert code==200 and result['ecosystem']['waypoints'][0]['status']=='arrived',(code,result)
assert result['smart_waiting']['active'] is None
control=result['smart_waiting']['control']
assert control['point_key']=='stop:1' and int(control['free_seconds'])==180
switch=dict(action='set_waiting',order_id=test_order,source=source,session_id=int(control['id']),driver_lat=-.915,driver_lng=119.91)
code, started=request('smart_waiting.php',{**switch,'enabled':True},actor='driver')
assert code==200 and started['smart_waiting']['active']['point_key']=='stop:1',(code,started)
code, visible=request('smart_waiting.php',action_body)
assert code==200 and visible['smart_waiting']['active']['point_key']=='stop:1',(code,visible)
code, stopped=request('smart_waiting.php',{**switch,'enabled':False},actor='driver')
assert code==200 and stopped['smart_waiting']['active'] is None,(code,stopped)
print('PASS arrival binds the stop waiting switch, customer sees timer, driver can stop it')
code,result=progress('arrived_delivery',-.923,119.923)
assert code==200 and result['success'],(code,result)
assert progress('finished',-.92,119.92)[0]==409
code,result=request('customer_order_action.php',dict(order_id=test_order,source=source,action='confirm_received'))
assert code==200 and result['success'],(code,result)
code,result=progress('finished',-.92,119.92)
assert code==200 and result['success'],(code,result)
assert progress('finished',-.92,119.92)[1].get('idempotent') is True
print('PASS direct pickup/destination correction, protected fare, stop policy and OTP-free finish')

# A ride updates its authoritative road-route snapshot alongside the coordinates.
db("""INSERT INTO orders(order_id,user_id,driver,status,order_type,pickup_lat,pickup_lng,user_lat,user_lng,
    delivery_lat,delivery_lng,pickup_address,delivery_address,price,original_price,escrow_amount,driver_settlement_status,payment_method)
    VALUES('RIDE-LOCATION-TEST',1,'anna_private','driver_accepted','Transbike',-.9,119.9,-.9,119.9,
    -.92,119.92,'A','B',17000,17000,17000,'held','balance')""")
ride='RIDE-LOCATION-TEST'
ride_id=int(db("SELECT id FROM orders WHERE order_id='RIDE-LOCATION-TEST'"))
prior_cash=int(db("SELECT balance FROM users WHERE id=1"))
code,answer=request('driver_propose_location.php',{**proposal,'order_id':ride,'source':'orders'},actor='driver')
assert code==200 and answer['applied'],(code,answer)
assert db(f"SELECT CONCAT(status,':',price,':',escrow_amount,':',duration_minutes) FROM orders WHERE id={ride_id}")=='driver_accepted:17000:17000:5'
assert abs(float(db(f"SELECT user_lat FROM orders WHERE id={ride_id}"))+.904)<1e-7
assert db(f"SELECT COUNT(*) FROM ride_server_routes WHERE order_db_id={ride_id} AND version=1")=='1'
assert int(db("SELECT balance FROM users WHERE id=1"))==prior_cash
print('PASS ride correction writes the road route and preserves held TransPay')

from group_food_test import verify_grouped_food
verify_grouped_food(request, db, tokens)


# Both drivers have active offers. Their native requests must leave one owner.
db("""UPDATE orders SET status='finished' WHERE driver IN ('anna_private','budi_private');
    UPDATE pickup_orders SET status='finished' WHERE driver_username IN ('anna_private','budi_private');
    UPDATE driver_profiles SET is_online=1,is_busy=0 WHERE user_id IN (2,3);
    UPDATE users SET balance=200000 WHERE id IN (2,3);
    INSERT INTO orders(order_id,user_id,driver,status,order_type,driver_type,pickup_lat,pickup_lng,user_lat,user_lng,
      delivery_lat,delivery_lng,pickup_address,delivery_address,price,original_price,payment_method,note)
    VALUES('RIDE-CLAIM-RELEASE',1,'','offered','Transbike','bike',-.9,119.9,-.9,119.9,-.92,119.92,'A','B',17000,17000,'cash','');""")
race_id = int(db("SELECT id FROM orders WHERE order_id='RIDE-CLAIM-RELEASE'"))
db(f"""INSERT INTO driver_dispatch_offers
      (source_table,order_id,driver_username,action_token,expired_at,outcome) VALUES
      ('orders',{race_id},'anna_private','fixture-claim-anna',DATE_ADD(NOW(), INTERVAL 60 SECOND),'offered'),
      ('orders',{race_id},'budi_private','fixture-claim-budi',DATE_ADD(NOW(), INTERVAL 60 SECOND),'offered')""")
def claim(actor):
    return request('driver_accept_order_native.php', {'source':'orders','id':race_id}, actor=actor)
with ThreadPoolExecutor(max_workers=2) as pool:
    outcomes = list(pool.map(claim, ('driver','other-driver')))
assert sorted(status for status, _ in outcomes) == [200,409], outcomes
assert db(f"SELECT status FROM orders WHERE id={race_id}") == 'driver_accepted'
print('PASS concurrent claim has exactly one driver')

paid_id = 'DTD-' + 'a' * 24
db(f"""INSERT INTO driver_duitku_deposits
      (order_id,user_id,request_key,amount,environment,merchant_code,channel,state,provider_reference,
       expires_at,paid_at,credited_at)
      VALUES('{paid_id}',2,'fixture-paid',10000,'sandbox','DSFIXTURE','SP','PAID','fixture-qr',
       DATE_ADD(NOW(), INTERVAL 1 HOUR),NOW(),NOW())""")
balance_before = db("SELECT balance FROM users WHERE id=2")
ledger_before = db(f"SELECT COUNT(*) FROM wallet_transactions WHERE reference='DUITKU-{paid_id}'")
callback = urllib.parse.urlencode({'merchantOrderId': paid_id, 'merchantCode': 'DSFIXTURE',
    'amount': '10000', 'reference': 'fixture-qr', 'resultCode': '00',
    'signature': hmac.new(b'fixture-only', f'DSFIXTURE10000{paid_id}'.encode(), hashlib.sha256).hexdigest()}).encode()
for _ in range(2):
    http = urllib.request.Request('http://127.0.0.1:18349/driver_duitku_callback.php', callback)
    with urllib.request.urlopen(http, timeout=12) as response:
        assert response.status == 200 and json.load(response)['success']
assert db("SELECT balance FROM users WHERE id=2") == balance_before
assert db(f"SELECT COUNT(*) FROM wallet_transactions WHERE reference='DUITKU-{paid_id}'") == ledger_before
print('PASS repeated callback on a reconciled Duitku deposit has no second credit')
