<?php
declare(strict_types=1);
// Isolated, backward-compatible V10 identity proof.
function e2e_hash_identity(array $key): string {
    return hash('sha256',$key['encryption']."\n".$key['signing']);
}

function e2e_verify_device_proof(array $key,string $body): bool {
    $when=(string)($_SERVER['HTTP_X_E2EE_TIME']??'');
    $signature=(string)($_SERVER['HTTP_X_E2EE_PROOF']??'');
    if (!preg_match('/^[0-9]{10}$/D',$when) || abs(time()-(int)$when)>120 || strlen($signature)>144) return false;
    $bytes=base64_decode($signature,true);
    if ($bytes===false || $bytes==='') return false;
    $pem="-----BEGIN PUBLIC KEY-----\n".chunk_split($key['signing'],64,"\n")."-----END PUBLIC KEY-----\n";
    $signed="transiva-chat-device-v1\n".$when."\n".hash('sha256',native_bearer_token())."\n".hash('sha256',$body);
    return @openssl_verify($signed,$bytes,$pem,OPENSSL_ALGO_SHA256)===1;
}

function e2e_v10_status(int $uid,string $raw): array {
    $record=e2e_identity_record($uid);
    $own=e2e_public_identity($record);
    return ['identity_v10'=>true,'own_key'=>$own,'own_fingerprint'=>$own ? e2e_hash_identity($own) : '',
        'device_verified'=>$own && !empty($record['proof_required']) && e2e_verify_device_proof($own,$raw),
        'server_epoch'=>time()];
}
