<?php
declare(strict_types=1);
// Run --daemon under a process supervisor, or --watch from a once-per-minute cron. CLI only.
if(PHP_SAPI!=='cli'){http_response_code(404);exit;}
require_once dirname(__DIR__).'/config.php';
define('TRANSIVA_FCM_WORKER',true);
require_once dirname(__DIR__).'/send_fcm.php';
require_once dirname(__DIR__).'/driver_dispatch_helper.php';
require_once dirname(__DIR__).'/scheduled_ride_helper.php';
require_once dirname(__DIR__).'/order_push_dispatcher.php';
require_once dirname(__DIR__).'/customer_wallet_notification_helper.php';
require_once dirname(__DIR__).'/chat_notification_helper.php';
require_once dirname(__DIR__).'/food_pending_expiry_helper.php';
require_once dirname(__DIR__).'/food_group_checkout_helper.php';
require_once dirname(__DIR__).'/merchant_account_erasure_helper.php';
require_once dirname(__DIR__).'/qris_internal_orders.php';
require_once dirname(__DIR__).'/native_auth.php';
require_once dirname(__DIR__).'/trans_simpel_queue.php';
require_once dirname(__DIR__).'/admin_ai_driver_actions.php';
mysqli_report(MYSQLI_REPORT_ERROR|MYSQLI_REPORT_STRICT);
// All V13 instances share a private file lease. Phased mode requires a single host
// and stopping all old workers before deployment (see README).
require_once dirname(__DIR__).'/realtime_v130_hint.php';
$phase=filter_var($env['V130_SINGLE_HOST_WORKER_PHASE']??false,FILTER_VALIDATE_BOOLEAN);
$leaseRoot=tv130_root(true);$lease=null;
if($leaseRoot){
    $lp=$leaseRoot.'/outbox-worker.lock';
    if(!is_link($lp)){$lease=@fopen($lp,'c');if(is_resource($lease)){@chmod($lp,0600);if(!flock($lease,LOCK_EX|LOCK_NB)){fclose($lease);exit;}}}
}
if($phase&&!is_resource($lease)){error_log('V130_WORKER_LEASE_UNAVAILABLE');exit(75);}
$lock=mysqli_query($conn,"SELECT GET_LOCK('transiva_outbox_worker_v28',0) AS acquired");
if((int)(mysqli_fetch_assoc($lock)['acquired']??0)!==1)exit;
if($phase){
    // Named lock checks that a legacy worker is not running at startup; the file
    // lease coordinates subsequent V13 reconnects. Never run mixed versions.
    mysqli_query($conn,"SELECT RELEASE_LOCK('transiva_outbox_worker_v28')");
    $GLOBALS['tv130_worker_file_lease']=true;
}
worker_heartbeat('running');
register_shutdown_function(function()use($phase,$lease){
    worker_heartbeat(error_get_last()?'interrupted':'stopped');
    if(!$phase&&isset($GLOBALS['conn'])){try{mysqli_query($GLOBALS['conn'],"SELECT RELEASE_LOCK('transiva_outbox_worker_v28')");}catch(Throwable $ignored){}}
    if(is_resource($lease))fclose($lease);
});
$dispatchScan=[];
$nextQrisRetry=0.0;
$nextSimpelPromotion=0.0;
$nextDispatch=0.0;$nextHeartbeat=0.0;$nextCleanup=0.0;$nextGroupExpiry=0.0;
$watch=in_array('--watch',$argv,true)||in_array('--daemon',$argv,true);$deadline=in_array('--daemon',$argv,true)?PHP_FLOAT_MAX:microtime(true)+55;
for($i=0;($watch||$i<200) && microtime(true)<$deadline;$i++){
    if(microtime(true)>=$nextHeartbeat){worker_heartbeat('running');$nextHeartbeat=microtime(true)+10;}
    if (microtime(true)>=$nextSimpelPromotion) {
        $nextSimpelPromotion=microtime(true)+5;
        try { simpel_queue_batch($conn); }
        catch (Throwable $error) { error_log('SIMPLE_QUEUE_WORKER_FAILED '.get_class($error)); }
    }
    if (microtime(true) >= $nextQrisRetry) {
        $nextQrisRetry = microtime(true)+5;
        try {
            $pendingQris = native_table_exists($conn, 'duitku_internal_order_fulfillment')
                && native_table_exists($conn, 'duitku_sandbox_payments') ? $conn->query("SELECT f.merchant_order_id
                FROM duitku_internal_order_fulfillment f JOIN duitku_sandbox_payments p USING (merchant_order_id)
                WHERE f.order_db_id IS NULL AND f.receipt_json IS NULL AND p.state='paid'
                AND (f.last_attempt_at IS NULL OR f.last_attempt_at < DATE_SUB(NOW(), INTERVAL 10 SECOND))
                ORDER BY f.last_attempt_at,f.created_at LIMIT 5")->fetch_all(MYSQLI_ASSOC) : [];
            foreach ($pendingQris as $payment) qi_retry_order($conn,$env,$payment['merchant_order_id']);
        } catch (Throwable $error) { error_log('QRIS order queue lookup failed'); }
    }
    // Prioritize explicit redispatch before automatic offer renewal.
    mysqli_begin_transaction($conn);
    $redispatch=$conn->query("SELECT id,event_key,payload_json FROM order_notification_outbox
        WHERE kind='driver_redispatch' AND ((status='pending' AND available_at<=NOW())
           OR (status='processing' AND locked_at<DATE_SUB(NOW(),INTERVAL 30 SECOND)))
        ORDER BY (event_key LIKE 'auto-dispatch:%'),available_at,id LIMIT 1 FOR UPDATE")->fetch_assoc();
    if($redispatch){
        $jobId=(int)$redispatch['id'];
        $conn->query("UPDATE order_notification_outbox SET status='processing',locked_at=NOW(),attempts=attempts+1 WHERE id=$jobId");
    }
    mysqli_commit($conn);
    if($redispatch){
        $automatic = false;
        try {
            $target=json_decode($redispatch['payload_json'],true,512,JSON_THROW_ON_ERROR);
            if(!in_array($target['source']??'', ['orders','pickup_orders'],true)||(int)($target['order_id']??0)<=0){
                throw new RuntimeException('INVALID_REDISPATCH_TARGET');
            }
            $automatic = !empty($target['automatic']);
            require_once dirname(__DIR__).'/order_accept_helper.php';
            if ($automatic && preg_match('/^auto-dispatch:(orders|pickup_orders):([1-9][0-9]*):reserved-([1-9][0-9]*)$/D',
                (string)$redispatch['event_key'],$reserved)
                && $reserved[1]===$target['source'] && (int)$reserved[2]===(int)$target['order_id']) {
                fo_expire_reservation($conn,$target['source'],(int)$target['order_id'],(int)$reserved[3]);
            }
            $dispatched=dd_dispatch_due_orders($conn,1,15,20,$target);
            if (!$dispatched) {
                $table = $target['source'];
                $oid = (int)$target['order_id'];
                $row = $conn->query("SELECT * FROM `$table` WHERE id=$oid")->fetch_assoc();
                $assigned = trim((string)($row['driver'] ?? '')) !== '' || trim((string)($row['driver_username'] ?? '')) !== '';
                $status = strtolower((string)($row['status'] ?? ''));
                $eligible = $row && !$assigned && in_array($status,oa_allowed($row,$table),true)
                    && ($table !== 'orders' || !food_driver_search_expired($row));
                if ($eligible && !dd_active_batch_offers($conn,$table,$oid)) throw new RuntimeException('REDISPATCH_TARGET_BUSY');
            }
            foreach($dispatched as $result){
                if(isset($result['error']) || (int)$result['id'] !== (int)$target['order_id'] || $result['table'] !== $target['source'])throw new RuntimeException('REDISPATCH_TARGET_FAILED');
                if (empty($result['assigned']) && ($result['reason']??'') === 'offer_insert_failed')
                    throw new RuntimeException('REDISPATCH_TARGET_FAILED');
                if ($automatic && empty($result['assigned']) && in_array($result['reason']??'', ['no_available_driver','no_new_driver'],true))
                    throw new RuntimeException('REDISPATCH_WAIT_FOR_DRIVER');
                if(!empty($result['assigned']) && empty($result['unchanged']) && isset($target['queued_at_ms'])){
                    $elapsed=max(0,(int)round(microtime(true)*1000)-(int)$target['queued_at_ms']);
                    error_log('DRIVER_CANCEL_TO_OFFER_MS '.$elapsed);
                }
            }
            order_push_finish($conn,$jobId,'sent');
        } catch(Throwable $error) {
            $attemptLimit = $automatic ? 30 : 5;
            $delaySeconds = $automatic ? 5 : 3;
            $conn->query("UPDATE order_notification_outbox
                SET status=IF(attempts>=$attemptLimit,'failed','pending'),available_at=DATE_ADD(NOW(),INTERVAL $delaySeconds SECOND),
                    locked_at=NULL,last_error='DRIVER_REDISPATCH_FAILED' WHERE id=$jobId");
        }
    }
    if(microtime(true)>=$nextDispatch){
        try{transiva_activate_due_scheduled_rides($conn);}catch(Throwable $e){error_log('SCHEDULED_RIDE_ACTIVATION_FAILED');}
        try{fpe_expire_batch($conn,10);}catch(Throwable $e){error_log('FOOD_EXPIRY_WORKER_UNAVAILABLE');}
        if(microtime(true)>=$nextGroupExpiry){
            try{if(native_table_exists($conn,'food_group_trips')) fg_expire_due($conn);}
            catch(Throwable $e){error_log('FOOD_GROUP_EXPIRY_WORKER_UNAVAILABLE');}
            $nextGroupExpiry=microtime(true)+10;
        }
        if(microtime(true)>=$nextCleanup){
            try{mae_cleanup_media($conn);}catch(Throwable $e){error_log('MERCHANT_MEDIA_WORKER_UNAVAILABLE');}
            $nextCleanup=microtime(true)+60;
        }
        try{tao_process_dispatch_retries($conn);}catch(Throwable $e){error_log('OFFICE_DISPATCH_RETRY_UNAVAILABLE');}
        foreach(dd_dispatch_due_orders($conn,20,15,20,null,$dispatchScan) as $dispatch){if(isset($dispatch['error']))error_log('DISPATCH_RETRY source='.$dispatch['table'].' id='.$dispatch['id']);}
        $nextDispatch=microtime(true)+3;
    }
    $cq=$conn->query("SELECT id FROM order_notification_outbox WHERE kind='chat_fcm' AND ((status='pending' AND available_at<=NOW()) OR (status='processing' AND locked_at<DATE_SUB(NOW(),INTERVAL 5 MINUTE))) ORDER BY id LIMIT 1");
    $chatIds=[];
    if($chatJob=$cq->fetch_assoc())$chatIds[]=(int)$chatJob['id'];
    if($chatIds)order_push_deliver_chat($conn,$chatIds);
    $fq=$conn->query("SELECT id FROM order_notification_outbox WHERE kind='fcm' AND ((status='pending' AND available_at<=NOW()) OR (status='processing' AND locked_at<DATE_SUB(NOW(),INTERVAL 5 MINUTE))) ORDER BY id LIMIT 3");
    $fcmIds=[];while($fr=$fq->fetch_assoc())$fcmIds[]=(int)$fr['id'];
    if($fcmIds)order_push_deliver_batch($conn,$fcmIds);
    $reminderIds = [];
    if (!$fcmIds && !$chatIds && !$redispatch) {
        $reminders = $conn->query("SELECT id FROM order_notification_outbox WHERE kind='".MELANI_PUSH_KIND."'
            AND ((status='pending' AND available_at<=NOW())
                OR (status='processing' AND locked_at<DATE_SUB(NOW(),INTERVAL 5 MINUTE)))
            ORDER BY id LIMIT 3");
        while ($reminder = $reminders->fetch_assoc()) $reminderIds[] = (int)$reminder['id'];
        if ($reminderIds) order_push_deliver_batch($conn,$reminderIds,MELANI_PUSH_KIND);
    }
    mysqli_begin_transaction($conn);
    $q=mysqli_query($conn,"SELECT * FROM order_notification_outbox WHERE kind NOT IN ('fcm','chat_fcm','driver_redispatch','melani_fcm') AND ((status='pending' AND available_at<=NOW()) OR (status='processing' AND locked_at<DATE_SUB(NOW(),INTERVAL 5 MINUTE))) ORDER BY id LIMIT 1 FOR UPDATE");
    $job=mysqli_fetch_assoc($q);
    if(!$job){mysqli_rollback($conn);if($fcmIds||$chatIds||$redispatch||$reminderIds)continue;if($watch){$paused=tv130_worker_suspend($conn);sleep(1);if($paused)tv130_worker_resume($conn);continue;}break;}
    $id=(int)$job['id'];$attempt=(int)$job['attempts']+1;
    mysqli_query($conn,"UPDATE order_notification_outbox SET status='processing',locked_at=NOW(),attempts=$attempt WHERE id=$id");
    mysqli_commit($conn);
    $p=[];
    try{
        $p=json_decode((string)$job['payload_json'],true,512,JSON_THROW_ON_ERROR);
        if($job['kind']==='wallet_fcm'){
            $delivery=customer_wallet_deliver_notification($conn,$p);
            if($delivery==='unavailable'){
                // A token may be refreshed after the user returns to the app. Retry with a bound.
                if($attempt>=8)mysqli_query($conn,"UPDATE order_notification_outbox SET status='expired',payload_json='{}',last_error='RECIPIENT_TOKEN_UNAVAILABLE' WHERE id=$id");
                else {
                    $delay=min(3600,60*(2**min(6,$attempt-1))+random_int(0,30));
                    mysqli_query($conn,"UPDATE order_notification_outbox SET status='pending',available_at=DATE_ADD(NOW(),INTERVAL $delay SECOND),last_error='RECIPIENT_TOKEN_UNAVAILABLE' WHERE id=$id");
                }
                continue;
            }
        }elseif($job['kind']==='food_stats'){
            mysqli_begin_transaction($conn);
            foreach($p['items'] as $item){$mid=(int)$item['id'];$qty=max(1,(int)$item['qty']);$restaurant=(int)$p['restaurant_id'];
                $st=mysqli_prepare($conn,'UPDATE merchant_menu_meta SET sales_count=sales_count+? WHERE menu_id=? AND restaurant_id=?');mysqli_stmt_bind_param($st,'iii',$qty,$mid,$restaurant);mysqli_stmt_execute($st);mysqli_stmt_close($st);
            }
            require_once dirname(__DIR__).'/merchant_daily_stats_helper.php';merchant_daily_stats_mark_dirty($conn,(int)$p['restaurant_id']);
        }elseif($job['kind']==='offline_nudge'){
            don_notify_offline_nearby($conn,($p['source']??'orders'),(int)$p['id'],$p['driver_type'],(float)$p['latitude'],(float)$p['longitude'],$p['address'],$p['order_type'],$p['reason'],8,5);
        }else throw new RuntimeException('UNKNOWN_NOTIFICATION_KIND');
        mysqli_query($conn,"UPDATE order_notification_outbox SET status='sent',sent_at=NOW(),payload_json='{}',last_error=NULL WHERE id=$id");
        if($job['kind']==='food_stats')mysqli_commit($conn);
    }catch(Throwable $e){
        if($job['kind']==='food_stats')mysqli_rollback($conn);
        $delay=min(3600,15*(2**min(8,$attempt)));$state=$attempt>=8?'failed':'pending';
        if($job['kind']==='fcm'&&($p['data']['event']??'')==='new_order'){
            $delay=min(4,max(1,$attempt));
            $offerExpiry=strtotime((string)($p['data']['offer_expired_at']??''));
            if($offerExpiry&&$offerExpiry<=time()+$delay){$state='expired';}
        }
        if($job['kind']==='wallet_fcm')$delay=min(3600,$delay+random_int(0,max(1,intdiv($delay,4))));
        $safeError=fcm_delivery_error($e); // No tokens, addresses or provider response in persistent errors.
        $st=mysqli_prepare($conn,'UPDATE order_notification_outbox SET status=?,available_at=DATE_ADD(NOW(),INTERVAL ? SECOND),last_error=? WHERE id=?');
        mysqli_stmt_bind_param($st,'sisi',$state,$delay,$safeError,$id);mysqli_stmt_execute($st);mysqli_stmt_close($st);
        error_log('ORDER_OUTBOX_RETRY id='.$id.' attempt='.$attempt.' code='.$safeError);
    }
}
