<?php
declare(strict_types=1);

if (PHP_SAPI!=='cli') {
    http_response_code(404);
    exit;
}

$root=sys_get_temp_dir().'/transiva-chat-test-'.bin2hex(random_bytes(8));
putenv('TRANSIVA_MEDIA_ROOT='.$root);
require_once dirname(__DIR__).'/chat_e2ee_storage.php';
require_once dirname(__DIR__).'/chat_e2ee_device_identity_v10.php';
function native_bearer_token(): string { return $GLOBALS['identity_test_token'] ?? 'test-token-A'; }


function chat_test(bool $test,string $message): void {
    if (!$test) throw new RuntimeException($message);
    echo "PASS $message\n";
}

try {
    $key=['encryption'=>'legacy-public','signing'=>'legacy-signing'];
    $fp=hash('sha256',$key['encryption']."\n".$key['signing']);
    e2e_register(901,$key);
    chat_test(e2e_identity(901)===$key && empty(e2e_identity_record(901)['proof_required']),'Legacy registration remains unchanged');
    chat_test(!e2e_confirm_identity(901,str_repeat('0',64)),'Wrong fingerprint cannot confirm identity');
    chat_test(e2e_confirm_identity(901,$fp) && !empty(e2e_identity_record(901)['proof_required']),'Same identity enables proof enforcement without key change');
    chat_test(e2e_confirm_identity(901,$fp) && e2e_identity(901)===$key,'Repeated verification preserves original public identity');
    e2e_register(901,$key);
    chat_test(!empty(e2e_identity_record(901)['proof_required']),'Old registration cannot downgrade proof enforcement');
    $replacement=['encryption'=>'new-public','signing'=>'new-signing'];
    try { e2e_register(901,$replacement,true); throw new RuntimeException('Registration replaced key'); }
    catch (DomainException $expected) { chat_test(e2e_identity(901)===$key,'Different key cannot silently replace identity'); }
    chat_test(e2e_replace_identity(901,$replacement,$fp),'Explicit recovery can rotate key');
    chat_test(!e2e_confirm_identity(901,$fp) && e2e_identity(901)===$replacement,'Stale proof cannot change rotated identity');
    e2e_register(902,$key,true);
    chat_test(!empty(e2e_identity_record(902)['proof_required']),'New V10 registration requires proof thereafter');

    $ec=openssl_pkey_new(['private_key_type'=>OPENSSL_KEYTYPE_EC,'curve_name'=>'prime256v1']);
    chat_test($ec!==false,'EC test key generated');
    $details=openssl_pkey_get_details($ec);
    $pub=preg_replace('/-----[^-]+-----|\s+/','',$details['key']);
    $real=['encryption'=>'fixture-public','signing'=>$pub];
    $raw='{"action":"verify_identity"}';
    $timestamp=(string)time();
    $data="transiva-chat-device-v1\n".$timestamp."\n".hash('sha256',native_bearer_token())."\n".hash('sha256',$raw);
    chat_test(openssl_sign($data,$signature,$ec,OPENSSL_ALGO_SHA256),'Request proof generated');
    $_SERVER['HTTP_X_E2EE_TIME']=$timestamp;
    $_SERVER['HTTP_X_E2EE_PROOF']=base64_encode($signature);
    chat_test(e2e_verify_device_proof($real,$raw),'Valid signed request proves possession');
    chat_test(!e2e_verify_device_proof($real,$raw.' '),'Modified request fails proof');
    $GLOBALS['identity_test_token']='different-token';
    chat_test(!e2e_verify_device_proof($real,$raw),'Different login token fails proof');
    $GLOBALS['identity_test_token']='test-token-A';
    e2e_register(903,$real,true);
    chat_test(e2e_v10_status(903,$raw)['device_verified']===true,'Signed same-device status is verified');
    chat_test(e2e_v10_status(904,$raw)['device_verified']===false,'Unknown identity is not verified');
    $_SERVER['HTTP_X_E2EE_TIME']=(string)(time()-121);
    chat_test(!e2e_verify_device_proof($real,$raw),'Expired proof is rejected');
    unset($_SERVER['HTTP_X_E2EE_TIME'],$_SERVER['HTTP_X_E2EE_PROOF']);

    $id='12345678901234567890abcdefabcdef';
    $message=['id'=>$id,'sender'=>'11','recipient'=>'12','room'=>'order:123',
        'ciphertext'=>'local-test-fixture','signature'=>'local-test-signature'];
    $route=['channel'=>'order'];
    chat_test(e2e_put(12,$message,$route),'Antrean pesan tersimpan');
    chat_test(!e2e_put(12,$message,$route),'Pengiriman ulang sebelum terima tidak membuat duplikat');
    chat_test(count(e2e_pull(12,'')['items'])===1,'Penerima mendapat satu pesan');
    e2e_ack(12,['11-'.$id]);
    chat_test((e2e_receipts(11,['12-'.$id])['12-'.$id]??0)===2,'Status diterima tercatat');
    chat_test(!e2e_put(12,$message,$route),'Pengiriman ulang setelah diterima tidak membuat duplikat');
    chat_test(count(e2e_pull(12,'')['items'])===0,'Pesan yang diterima tidak dikirim kembali');
    e2e_mark_read(12,['11-'.$id]);
    chat_test((e2e_receipts(11,['12-'.$id])['12-'.$id]??0)===3,'Status dibaca tercatat');

    // A queued message keeps its ID across application upgrades and reconnects.
    foreach (['order'=>[21,22],'merchant'=>[22,23],'barber'=>[21,23]] as $channel=>[$sender,$recipient]) {
        $wire=$message;
        $wire['id']=substr(hash('sha256',$channel),0,32);
        $wire['sender']=(string)$sender;
        $wire['recipient']=(string)$recipient;
        $wire['room']=$channel.':321';
        chat_test(e2e_put($recipient,$wire,['channel'=>$channel]),"$channel menyimpan antrean saat penerima belum terhubung");
        $pages=e2e_pull($recipient,'');
        $delivered=$pages['items'][0]??[];
        chat_test(($delivered['id']??null)===$wire['id'] && ($delivered['room']??null)===$wire['room'],
            "$channel menerima amplop pertama setelah tersambung");
        chat_test(!e2e_put($recipient,$wire,['channel'=>$channel]),"$channel nirkoneksi mengulang ID tanpa duplikasi");
        e2e_ack($recipient,[$sender.'-'.$wire['id']]);
    }

    e2e_typing(11,12,'order:123',true);
    e2e_typing(11,12,'barber:333',true);
    chat_test(e2e_typing(12,11,'order:123',null),'Indikator muncul di ruang asal');
    chat_test(!e2e_typing(13,11,'order:123',null),'Indikator tidak terbaca oleh akun lain');
    e2e_typing(11,12,'order:123',false);
    chat_test(!e2e_typing(12,11,'order:123',null),'Indikator hilang setelah dibersihkan');
    chat_test(e2e_typing(12,11,'barber:333',null),'Indikator ruang lain tetap tersedia');
    e2e_write(e2e_box(11).'/typing-rooms.json',[hash('sha256','12:barber:333')=>microtime(true)-1]);
    chat_test(!e2e_typing(12,11,'barber:333',null),'Indikator kedaluwarsa');
} finally {
    if (is_dir($root)) {
        $files=new RecursiveIteratorIterator(new RecursiveDirectoryIterator($root,FilesystemIterator::SKIP_DOTS),
            RecursiveIteratorIterator::CHILD_FIRST);
        foreach ($files as $file) {
            if ($file->isDir() && !$file->isLink()) rmdir($file->getPathname());
            else unlink($file->getPathname());
        }
        rmdir($root);
    }
}
