<?php
declare(strict_types=1);
if(PHP_SAPI!=='cli')exit(1);
require $argv[1].'/wallet_transfer_pin_proof.php';
function ok(bool $v,string $name):void{if(!$v)throw new RuntimeException($name);echo "PASS $name\n";}
$p=['request_id'=>'test-1','recipient'=>'receiver','amount'=>10000,'note'=>'test','quote_token'=>'quote'];
$h=password_hash('123456',PASSWORD_DEFAULT);$proof=wallet_transfer_pin_issue($h,1,'customer',$p,'session');
$check=fn(?array $payload=null,int $uid=1,string $role='customer',?string $token=null,string $session='session',?string $hash=null)=>wallet_transfer_pin_matches($hash??$h,$uid,$role,$payload??$p,$token??$proof,$session);
ok($check(),'valid proof');
ok(!$check($p,2),'other account denied');
ok(!$check($p,1,'driver'),'role denied');
ok(!$check($p,1,'customer',null,'another'),'session denied');
ok(!$check($p,1,'customer',''),'missing proof denied');
ok(!$check($p,1,'customer','invalid'),'invalid proof denied');
foreach(['request_id'=>'test-2','recipient'=>'other','amount'=>20000,'note'=>'other','quote_token'=>'other'] as $k=>$v){$changed=$p;$changed[$k]=$v;ok(!$check($changed),"changed $k denied");}
$expired=time()-2;$old=$expired.'.'.wallet_transfer_pin_signature($h,1,'customer',$p,$expired,'session');
ok(!$check($p,1,'customer',$old),'expired proof denied');
ok(!$check($p,1,'customer',null,'session',password_hash('111111',PASSWORD_DEFAULT)),'PIN change revokes proof');
