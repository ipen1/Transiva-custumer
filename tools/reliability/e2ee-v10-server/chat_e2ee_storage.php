<?php
declare(strict_types=1);
require_once __DIR__.'/transiva_media.php';

const E2E_TTL = 7*86400;
const E2E_MAX_ENVELOPE = 3200000;
const E2E_MAILBOX_BYTES = 32*1024*1024;
const E2E_MAILBOX_ITEMS = 512;
const E2E_STALE_MAILBOX_BYTES = 32*1024*1024;

function e2e_fs_directory(string $path): string {
    if (is_link($path) || (!is_dir($path) && !@mkdir($path,0700) && !is_dir($path))) throw new RuntimeException('Penyimpanan chat belum tersedia.');
    return $path;
}

function e2e_box(int $uid): string {
    if ($uid<1) throw new InvalidArgumentException('Akun tidak valid.');
    $root=e2e_fs_directory(tm_root());
    $root=e2e_fs_directory($root.'/chat-e2ee');
    return e2e_fs_directory($root.'/'.$uid);
}

function e2e_lock(int $uid,callable $body,bool $blocking=true): mixed {
    $directory=e2e_box($uid);
    $path=$directory.'/.lock';
    if (is_link($path)) throw new RuntimeException('Lokasi penyimpanan tidak valid.');
    $lock=fopen($path,'c');
    if (!$lock) throw new RuntimeException('Chat belum dapat mengunci antrean.');
    try {
        if (!flock($lock,LOCK_EX|($blocking ? 0 : LOCK_NB))) return null;
        return $body($directory);
    } finally {
        fclose($lock);
    }
}

function e2e_write(string $destination,array $value): void {
    $dir=dirname($destination);
    $bytes=json_encode($value,JSON_THROW_ON_ERROR|JSON_UNESCAPED_SLASHES);
    $temporary=tempnam($dir,'.tmp-');
    if ($temporary===false) throw new RuntimeException('File antrean belum dapat dibuat.');
    try {
        if (file_put_contents($temporary,$bytes)!==strlen($bytes) || !chmod($temporary,0600) || !rename($temporary,$destination)) {
            throw new RuntimeException('Antrean belum dapat disimpan.');
        }
    } finally {
        if (is_file($temporary)) @unlink($temporary);
    }
}

function e2e_read(string $file): ?array {
    if (!is_file($file)) return null;
    $value=file_get_contents($file);
    if ($value===false) throw new RuntimeException('Antrean belum dapat dibaca.');
    return json_decode($value,true,512,JSON_THROW_ON_ERROR);
}

function e2e_identity_record(int $uid): ?array {
    return e2e_read(e2e_box($uid).'/identity.json');
}

function e2e_public_identity(?array $record): ?array {
    return $record===null ? null : ['encryption'=>$record['encryption'],'signing'=>$record['signing']];
}

function e2e_identity(int $uid): ?array {
    return e2e_public_identity(e2e_identity_record($uid));
}

function e2e_register(int $uid,array $key,bool $verified=false): void {
    e2e_lock($uid,function (string $dir) use ($key,$verified) {
        $file=$dir.'/identity.json';
        $record=e2e_read($file);
        $existing=e2e_public_identity($record);
        if ($existing!==null && $existing!==$key) throw new DomainException('Perangkat lain masih terdaftar untuk chat aman.');
        if ($existing===null) e2e_write($file,$verified ? $key+['proof_required'=>true] : $key);
        elseif ($verified && empty($record['proof_required'])) {
            $record['proof_required']=true;
            e2e_write($file,$record);
        }
    });
}

// Called only after the endpoint has verified a signature from the registered key.
// Recheck the fingerprint under the same lock as recovery; never overwrite keys.
function e2e_confirm_identity(int $uid,string $expected): bool {
    return e2e_lock($uid,static function (string $dir) use ($expected) {
        $file=$dir.'/identity.json';
        $record=e2e_read($file);
        $key=e2e_public_identity($record);
        if (!$key || !hash_equals(hash('sha256',$key['encryption']."\n".$key['signing']),$expected)) return false;
        if (empty($record['proof_required'])) {
            $record['proof_required']=true;
            e2e_write($file,$record);
        }
        return true;
    });
}

function e2e_replace_identity(int $uid,array $key,string $expected): bool {
    return e2e_lock($uid,static function (string $dir) use ($key,$expected) {
        $file=$dir.'/identity.json';
        $old=e2e_public_identity(e2e_read($file));
        if ($old===$key) return true;
        if (!$old || !hash_equals(hash('sha256',$old['encryption']."\n".$old['signing']),$expected)) return false;
        e2e_write($file,$key+['proof_required'=>true]);
        return true;
    });
}

function e2e_recovery_attempt(int $uid): bool {
    return e2e_lock($uid,static function (string $dir) {
        $file=$dir.'/recovery-attempt.json';
        $now=time();
        $state=e2e_read($file)??[];
        if ((int)($state['until']??0)<=$now) $state=['count'=>0,'until'=>$now+900];
        if ($state['count']>=5) return false;
        ++$state['count'];
        e2e_write($file,$state);
        return true;
    });
}

function e2e_id(string $value): bool {
    return preg_match('/^[a-f0-9]{32}$/D',$value)===1;
}

function e2e_queue_snapshot(string $dir): array {
    $paths=[];
    $bytes=0;
    $receipts=glob($dir.'/ack-*.json') ?: [];
    foreach (array_merge(glob($dir.'/msg-*.json') ?: [],$receipts) as $file) {
        $time=filemtime($file);
        if ($time === false || $time < time()-E2E_TTL) { @unlink($file); continue; }
        if (str_starts_with(basename($file),'msg-')) {
            $paths[]=$file;
            $bytes+=filesize($file);
        }
    }
    return [$paths,$bytes];
}

function e2e_stale_index(string $dir,array $paths,string $fingerprint): array {
    $file="$dir/stale-index.json";
    $existing=e2e_read($file);
    if (($existing['fingerprint']??'')===$fingerprint && is_array($existing['names']??null)) return $existing['names'];
    $stale=[];
    foreach ($paths as $path) {
        $record=e2e_read($path);
        if (($record['message']['recipient_fingerprint']??'')!==$fingerprint) $stale[basename($path)]=true;
    }
    e2e_write($file,['fingerprint'=>$fingerprint,'names'=>$stale]);
    return $stale;
}

function e2e_put(int $uid,array $message,array $route=[]): bool {
    $name=$message['sender'].'-'.$message['id'];
    return e2e_lock($uid,function (string $dir) use ($name,$message,$route) {
        [$paths,$size]=e2e_queue_snapshot($dir);
        $file="$dir/msg-$name.json";
        $receipt="$dir/ack-$name.json";
        $hash=hash('sha256',json_encode($message,JSON_THROW_ON_ERROR|JSON_UNESCAPED_SLASHES));
        $prior=e2e_read($receipt) ?? e2e_read($file);
        if ($prior!==null) {
            if (!hash_equals((string)$prior['hash'],$hash)) throw new InvalidArgumentException('ID pesan sudah digunakan.');
            return false;
        }
        $current=e2e_read("$dir/identity.json");
        $active=count($paths);
        if ($current && isset($message['recipient_fingerprint'])) {
            $fingerprint=hash('sha256',$current['encryption']."\n".$current['signing']);
            if (!hash_equals($fingerprint,$message['recipient_fingerprint'])) {
                throw new DomainException('Identitas perangkat berubah. Periksa kode keamanan.');
            }
            if (!empty($current['proof_required'])) {
                $staleIndex=e2e_stale_index($dir,$paths,$fingerprint);
                $active=0;
                $size=0;
                $stale=[];
                $staleBytes=0;
                foreach ($paths as $path) {
                    $bytes=(int)filesize($path);
                    if (!isset($staleIndex[basename($path)])) {
                        ++$active;
                        $size+=$bytes;
                    } else {
                        $stale[$path]=['time'=>(int)filemtime($path),'bytes'=>$bytes];
                        $staleBytes+=$bytes;
                    }
                }
                if ($staleBytes>E2E_STALE_MAILBOX_BYTES || count($stale)>E2E_MAILBOX_ITEMS) {
                    uasort($stale,static fn(array $a,array $b): int => $a['time']<=>$b['time']);
                    $staleCount=count($stale);
                    foreach ($stale as $path=>$item) {
                        if ($staleBytes<=E2E_STALE_MAILBOX_BYTES && $staleCount<=E2E_MAILBOX_ITEMS) break;
                        if (@unlink($path)) { $staleBytes-=$item['bytes']; --$staleCount; }
                    }
                }
                if (isset($staleIndex[basename($file)])) {
                    unset($staleIndex[basename($file)]);
                    e2e_write("$dir/stale-index.json",['fingerprint'=>$fingerprint,'names'=>$staleIndex]);
                }
            }
        }
        $encoded=json_encode($message,JSON_THROW_ON_ERROR|JSON_UNESCAPED_SLASHES);
        if ($active>=E2E_MAILBOX_ITEMS || strlen($encoded)+$size>E2E_MAILBOX_BYTES) throw new DomainException('Antrean penerima penuh. Coba lagi setelah penerima online.',429);
        e2e_write($file,['hash'=>$hash,'message'=>$message,'route'=>$route]);
        return true;
    });
}

function e2e_pull(int $uid,string $cursor,string $fingerprint=""): array {
    return e2e_lock($uid,function (string $dir) use ($cursor,$fingerprint) {
        [$paths]=e2e_queue_snapshot($dir);
        sort($paths,SORT_STRING);
        $identity=e2e_read("$dir/identity.json");
        if ($fingerprint!=='' && $identity && !hash_equals(hash('sha256',$identity['encryption']."\n".$identity['signing']),$fingerprint)) {
            return ['items'=>[],'next'=>''];
        }
        $stale=$fingerprint!=='' && !empty($identity['proof_required'])
            ? e2e_stale_index($dir,$paths,$fingerprint) : [];
        $items=[]; $next=''; $size=0;
        foreach ($paths as $path) {
            $basename=basename($path);
            if (isset($stale[$basename])) continue;
            $name=substr($basename,4,-5);
            if ($cursor!=='' && strcmp($name,$cursor)<=0) continue;
            // A committed acknowledgement remains authoritative if the process died before unlink.
            if (is_file($dir.'/ack-'.$name.'.json')) continue;
            $record=e2e_read($path);
            if (!$record || ($fingerprint!=='' && ($record['message']['recipient_fingerprint']??'')!==$fingerprint)) continue;
            if (count($items)>=15 || ($items && $size+filesize($path)>E2E_MAX_ENVELOPE+8192)) return ['items'=>$items,'next'=>$next];
            $items[]=$record['message']+['route'=>$record['route']??[]];
            $size+=filesize($path);
            $next=$name;
        }
        return ['items'=>$items,'next'=>''];
    });
}

function e2e_ack(int $uid,array $names): void {
    e2e_lock($uid,function (string $dir) use ($names) {
        foreach ($names as $name) {
            $file="$dir/msg-$name.json";
            $record=e2e_read($file);
            if ($record===null) continue;
            $receipt="$dir/ack-$name.json";
            if (!is_file($receipt)) e2e_write($receipt,['hash'=>$record['hash'],'state'=>2]);
            @unlink($file);
        }
    });
}

function e2e_mark_read(int $uid,array $names): array {
    return e2e_lock($uid,function (string $dir) use ($names) {
        $result=['items'=>[],'retry'=>[],'expired'=>[]];
        foreach (array_unique($names) as $name) {
            $path="$dir/ack-$name.json";
            $receipt=e2e_read($path);
            if ($receipt && filemtime($path)>=time()-E2E_TTL) {
                if (($receipt['state']??2)<3) {
                    $receipt['state']=3;
                    e2e_write($path,$receipt);
                }
                $result['items'][]=$name;
                continue;
            }
            $pending="$dir/msg-$name.json";
            $age=is_file($pending) ? filemtime($pending) : false;
            $result[$age!==false && $age>=time()-E2E_TTL ? 'retry' : 'expired'][]=$name;
        }
        return $result;
    });
}

function e2e_receipts(int $sender,array $names): array {
    $states=[];
    foreach ($names as $name) {
        [$recipient,$id]=explode('-',$name,2);
        $root=tm_root().'/chat-e2ee';
        $dir=$root.'/'.(int)$recipient;
        if (is_link($root) || is_link($dir) || !is_dir($dir)) continue;
        $path="$dir/ack-$sender-$id.json";
        if (!is_file($path) || is_link($path) || filemtime($path)<time()-E2E_TTL) continue;
        $receipt=e2e_read($path);
        if ($receipt) $states[$name]=($receipt['state']??2)===3 ? 3 : 2;
    }
    return $states;
}

function e2e_typing(int $uid,int $peer,string $room,?bool $active): bool {
    $now=microtime(true);
    $outgoing=hash('sha256',$peer.":".$room);
    if ($active!==null) {
        e2e_lock($uid,static function (string $dir) use ($outgoing,$active,$now) {
            $path="$dir/typing-rooms.json";
            $signals=array_filter(e2e_read($path)??[],static fn($expiry)=>is_numeric($expiry) && $expiry>$now);
            if ($active) {
                unset($signals[$outgoing]);
                $signals[$outgoing]=$now+6;
                $signals=array_slice($signals,-16,null,true);
            } else {
                unset($signals[$outgoing]);
            }
            if ($signals) e2e_write($path,$signals);
            elseif (is_file($path)) @unlink($path);
        });
    }
    $signals=e2e_read(e2e_box($peer).'/typing-rooms.json')??[];
    return ($signals[hash('sha256',$uid.":".$room)]??0)>$now;
}

function e2e_cleanup_some(int $limit=8): int {
    $root=tm_root().'/chat-e2ee';
    if (!is_dir($root) || is_link($root)) return 0;
    $offset="$root/.cleanup";
    $h=fopen($offset,'c+');
    if (!$h) return 0;
    try {
        if (!flock($h,LOCK_EX|LOCK_NB)) return 0;
        $cursor=(int)stream_get_contents($h);
        $boxes=array_map('intval',array_map('basename',glob("$root/[0-9]*",GLOB_ONLYDIR) ?: []));
        sort($boxes,SORT_NUMERIC);
        $done=0;
        foreach ($boxes as $uid) {
            if ($uid<=$cursor) continue;
            e2e_lock($uid,fn($d)=>e2e_queue_snapshot($d),false);
            $cursor=$uid;
            if (++$done===$limit) break;
        }
        rewind($h);ftruncate($h,0);fwrite($h,(string)($done===$limit?$cursor:0));fflush($h);
        return $done;
    } finally { fclose($h); }
}
