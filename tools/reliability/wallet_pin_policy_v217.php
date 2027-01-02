<?php
declare(strict_types=1);
if(PHP_SAPI!=='cli'){http_response_code(404);exit;}
require_once __DIR__.'/wallet-server/pin_failure_policy_v217.php';
foreach([0=>[1,0,4],4=>[5,5,0],5=>[6,0,4],9=>[10,15,0],14=>[15,60,0],19=>[20,240,0],24=>[25,720,0],25=>[25,720,0]] as $n=>$expected){
    if(transiva_pin_failure_policy($n)!==$expected)throw new RuntimeException("policy failed $n");
}
echo "PASS 8 PIN policy cases\n";
