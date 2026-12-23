<?php
require __DIR__.'/web/transiva_server_route.php';
$variants=[[[119.9,-0.9],[119.92,-0.92]],[[119.9,-0.9],[119.91,-0.915],[119.92,-0.92]],[[119.903,-0.904],[119.923,-0.923]],[[119.903,-0.904],[119.92,-0.92]],[[119.903,-0.904],[119.91,-0.915],[119.92,-0.92]],[[119.903,-0.904],[119.91,-0.915],[119.923,-0.923]]];
$variants[]=[[119.9,-0.9],[119.91,-0.915],[119.914,-0.916],[119.92,-0.92]];
$variants[]=[[119.9,-0.9],[119.91,-0.915],[119.914,-0.916],[119.917,-0.917],[119.92,-0.92]];
foreach($variants as $geometry){
    $points=tsr_points(array_map(fn($coord)=>['latitude'=>$coord[1],'longitude'=>$coord[0]],$geometry));
    $hash=hash('sha256',json_encode($points));
    $legs=array_fill(0,count($geometry)-1,['distance'=>2500,'duration'=>300]);
    $route=['code'=>'Ok','waypoints'=>array_fill(0,count($geometry),['distance'=>0]),
        'routes'=>[['distance'=>count($legs)*2500,'duration'=>count($legs)*300,'legs'=>$legs,
            'geometry'=>['coordinates'=>$geometry,'type'=>'LineString']]],
        'transiva'=>['route_hash'=>$hash,'points'=>$points]];
    file_put_contents(__DIR__.'/tmp/transiva_route_v2/'.$hash.'.json',json_encode($route));
}


// Deterministic farther TransFood destination for V5 integration regression.
$geometry=[[119.9,-0.9],[119.94,-0.94]];
$points=tsr_points(array_map(fn($coord)=>['latitude'=>$coord[1],'longitude'=>$coord[0]],$geometry));
$hash=hash('sha256',json_encode($points));
$route=['code'=>'Ok','waypoints'=>array_fill(0,2,['distance'=>0]),
    'routes'=>[['distance'=>8000,'duration'=>960,'legs'=>[['distance'=>8000,'duration'=>960]],
        'geometry'=>['coordinates'=>$geometry,'type'=>'LineString']]],
    'transiva'=>['route_hash'=>$hash,'points'=>$points]];
file_put_contents(__DIR__.'/tmp/transiva_route_v2/'.$hash.'.json',json_encode($route));

// Pure scheduling check. The faster first arrival can be worse when its store is unready.
require __DIR__.'/web/food_group_routing.php';
$durations=[[0,20,60,100],[20,0,60,20],[60,20,0,80],[100,20,80,0]];
$chosen=fg_best_schedule($durations,[1,2],[1=>200,2=>0]);
if ($chosen['path']!==[2,1] || (int)$chosen['seconds']!==220) throw new RuntimeException('Food route readiness regression');
