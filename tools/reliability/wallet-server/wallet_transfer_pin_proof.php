<?php
declare(strict_types=1);

/** Short-lived authorization for one exact wallet transfer, not a login credential. */
function wallet_transfer_pin_fields(array $p): array {
    foreach(['request_id','recipient','quote_token'] as $key)if(!isset($p[$key])||!is_string($p[$key]))throw new InvalidArgumentException('Detail transfer tidak valid.');
    if(isset($p['note'])&&!is_string($p['note']))throw new InvalidArgumentException('Catatan tidak valid.');
    if(!isset($p['amount'])||filter_var($p['amount'],FILTER_VALIDATE_INT)===false)throw new InvalidArgumentException('Nominal tidak valid.');
    $id = trim((string)($p['request_id'] ?? ''));
    $recipient = trim((string)($p['recipient'] ?? ''));
    $amount = (int)($p['amount'] ?? 0);
    $note = trim((string)($p['note'] ?? ''));
    $quote = trim((string)($p['quote_token'] ?? ''));
    if (!preg_match('/^[A-Za-z0-9._:-]{1,120}$/D',$id) || $recipient==='' || strlen($recipient)>255
        || $amount<=0 || strlen($note)>4096 || $quote==='' || strlen($quote)>8192)
        throw new InvalidArgumentException('Detail transfer tidak valid.');
    return [$id,$recipient,$amount,$note,hash('sha256',$quote)];
}
function wallet_transfer_pin_key_path(): string { return dirname(__DIR__,2).'/transiva-wallet-pin-key'; }
function wallet_transfer_pin_key(): string {
    $configured=$GLOBALS['env']['TRANSIVA_WALLET_PIN_SIGNING_KEY']??getenv('TRANSIVA_WALLET_PIN_SIGNING_KEY');
    $key=$configured===false||$configured===null||$configured==='' ? @file_get_contents(wallet_transfer_pin_key_path()) : $configured;
    if(!is_string($key)||!preg_match('/^[a-fA-F0-9]{64}$/D',trim($key)))throw new RuntimeException('Wallet PIN signing key unavailable.');
    return hex2bin(trim($key));
}
function wallet_transfer_pin_signature(string $hash,int $uid,string $role,array $payload,int $expiry,string $session): string {
    $derived=hash_hmac('sha256','transiva-wallet-pin-key-v217:'.$hash,wallet_transfer_pin_key(),true);
    return hash_hmac('sha256',json_encode(['wallet-transfer-v217',$uid,$role,wallet_transfer_pin_fields($payload),$expiry,hash('sha256',$session)],JSON_THROW_ON_ERROR),$derived);
}
function wallet_transfer_pin_issue(string $hash,int $uid,string $role,array $payload,string $session): string {
    if ($session==='' || !in_array($role,['customer','driver'],true)) throw new InvalidArgumentException('Sesi transfer tidak valid.');
    $expiry=time()+120;
    return $expiry.'.'.wallet_transfer_pin_signature($hash,$uid,$role,$payload,$expiry,$session);
}
function wallet_transfer_pin_matches(string $hash,int $uid,string $role,array $payload,mixed $proof,string $session): bool {
    if ($session==='' || $hash==='' || !is_string($proof) || !preg_match('/^(\d{10})\.([a-f0-9]{64})$/D',$proof,$m)) return false;
    $expiry=(int)$m[1];
    if ($expiry<time() || $expiry>time()+120) return false;
    try { return hash_equals(wallet_transfer_pin_signature($hash,$uid,$role,$payload,$expiry,$session),$m[2]); }
    catch (Throwable $e) { return false; }
}
function wallet_transfer_pin_authorized($db,int $uid,string $role,array $payload): bool {
    $st=mysqli_prepare($db,'SELECT pin_hash,locked_until FROM user_pins WHERE user_id=? LIMIT 1 FOR UPDATE');
    if (!$st) return false;
    try {
        mysqli_stmt_bind_param($st,'i',$uid);
        if (!mysqli_stmt_execute($st)) return false;
        mysqli_stmt_bind_result($st,$hash,$locked);
        if (mysqli_stmt_fetch($st)!==true || ($locked && strtotime($locked)>time())) return false;
        return wallet_transfer_pin_matches((string)$hash,$uid,$role,$payload,$payload['transfer_proof']??null,native_bearer_token());
    } finally { mysqli_stmt_close($st); }
}
