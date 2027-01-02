<?php
declare(strict_types=1);
/** Shared across verify and change; only a successful old PIN clears escalation. */
function transiva_pin_failure_policy(int $prior): array {
    $failed=min(25,max(0,$prior)+1);
    $tier=min(5,intdiv($failed,5));
    $minutes=($failed%5===0)?[0,5,15,60,240,720][$tier]:0;
    return [$failed,$minutes,$minutes?0:5-($failed%5)];
}
