#!/usr/bin/env python3
"""Compile the real dashboard presenter/repository with small deterministic UI/network fixtures."""
from pathlib import Path
import os, subprocess, tempfile
root=Path(__file__).resolve().parents[2]
src=root/'app/src/main/java'
with tempfile.TemporaryDirectory() as tmp:
 p=Path(tmp)
 def put(name,text):
  f=p/name;f.parent.mkdir(parents=True,exist_ok=True);f.write_text(text)
 put('android/content/Context.java','package android.content; public class Context {public Context getApplicationContext(){return this;}}')
 put('android/net/Uri.java','package android.net; public class Uri {public static String encode(String s){return s;}}')
 put('android/os/Looper.java','package android.os; public class Looper {public static Looper getMainLooper(){return new Looper();}}')
 put('android/os/SystemClock.java','package android.os; public class SystemClock {public static long now=20000;public static long elapsedRealtime(){return now;}}')
 put('android/os/Handler.java','''package android.os; import java.util.*;public class Handler {
 public static final List<Runnable> immediate=new ArrayList<>();static final Map<Runnable,Long> delayed=new LinkedHashMap<>();public Handler(Looper l){}
 public boolean post(Runnable r){immediate.add(r);return true;}public boolean postDelayed(Runnable r,long d){delayed.put(r,SystemClock.now+d);return true;}
 public void removeCallbacks(Runnable r){immediate.remove(r);delayed.remove(r);}public void removeCallbacksAndMessages(Object o){immediate.clear();delayed.clear();} public static void advance(long ms){SystemClock.now+=ms;for(Runnable r:new ArrayList<>(delayed.keySet()))if(delayed.containsKey(r)&&delayed.get(r)<=SystemClock.now){delayed.remove(r);r.run();}drain();}
 public static void drain(){while(!immediate.isEmpty())immediate.remove(0).run();}
 }''')
 prefix='com/transiva/app/'
 mocks={
 'ApiConfig':'public static final String ROOT="https://example.invalid/";',
 'CustomerResourceConfig':'public static org.json.JSONArray banners(android.content.Context c){return new org.json.JSONArray();}',
 'SessionManager':'public static String id="1";public SessionManager(android.content.Context c){}public String getId(){return id;}',
 'CustomerOrderState':'public static boolean isEnded(String s){return false;}public static boolean hasDriver(String s){return false;}',
 'UnifiedLiveOrderCenter':'public static void acceptDashboardSnapshot(android.content.Context c,org.json.JSONArray a,long t){}',
 'OrderStatusPresentation':'public static String label(String s,String service){return s;}',
 'TransivaNetworkMonitor':'public static boolean isOnline(){return true;}',
 'SmartTrafficV103':'public static long remaining(String s){return 0;}',
 'DashboardReadExecutor':'''public static final java.util.List<java.util.concurrent.FutureTask<?>> q=new java.util.ArrayList<>();
 public static <T> java.util.concurrent.Future<T> submit(java.util.concurrent.Callable<T> c){java.util.concurrent.FutureTask<T> f=new java.util.concurrent.FutureTask<>(c);q.add(f);return f;}
 public static <T> java.util.concurrent.Future<T> submitCritical(java.util.concurrent.Callable<T> c){return submit(c);}
 public static void drain(){while(!q.isEmpty()){q.remove(0).run();android.os.Handler.drain();}}''',
 'TransivaHttpRepository':'''public static int calls=0;public static boolean old=false,denied=false;
 public static class ServerResponseException extends Exception{public final int status;public final org.json.JSONObject response;public final long retryAfterMs=0;public ServerResponseException(String m,int s,org.json.JSONObject r){super(m);status=s;response=r;}}
 public static org.json.JSONObject getJsonWithin(android.content.Context c,String u,int ms){
 calls++;org.json.JSONObject r=new org.json.JSONObject().put("success",true).put("orders",new org.json.JSONArray()).put("promos",new org.json.JSONArray());
 if(u.contains("getBalance"))return r.put("balance",18000);
 if(u.contains("include_balance_v106")&&!old)r.put("core_user_id_v106",1).put("balance_v106",new org.json.JSONObject().put("status",denied?429:200).put("balance",18000).put("user_id",1).put("retry_after",90));return r;}
 '''
 }
 for name,body in mocks.items():put(prefix+name+'.java','package com.transiva.app; public class '+name+'{'+body+'}')
 put(prefix+'customer/data/DashboardStateCache.java','package com.transiva.app.customer.data; public class DashboardStateCache {public static boolean wasCanceled(android.content.Context c,String id,org.json.JSONObject o){return false;}}')
 put('Probe.java','''import com.transiva.app.*;import com.transiva.app.customer.data.*;import com.transiva.app.customer.domain.*;import com.transiva.app.customer.presentation.*;
 public class Probe{
 static void ck(boolean b,String s){if(!b)throw new AssertionError(s);System.out.println("PASS "+s);}
 static class View implements CustomerDashboardContract.View{
 int orders,balances,balanceErrors;boolean success;
 public void showLoading(boolean b){}public void finishRefresh(boolean s){success=s;}
 public void showSection(DashboardState.Section s,DashboardState d,boolean l){if(s==DashboardState.Section.ORDER)orders++;if(s==DashboardState.Section.BALANCE)balances++;}
 public void showError(DashboardState.Section s,String m){if(s==DashboardState.Section.BALANCE)balanceErrors++;}
 }
 public static void main(String[] args)throws Exception{
 CustomerDashboardRepositoryImpl repo=new CustomerDashboardRepositoryImpl(new android.content.Context());
 int n=TransivaHttpRepository.calls;var r=repo.loadCore(1,5000);
 ck(r.order!=null&&r.balance.balance==18000&&TransivaHttpRepository.calls==n+1,"one request for both sections");
 TransivaHttpRepository.old=true;n=TransivaHttpRepository.calls;r=repo.loadCore(1,5000);
 ck(r.balance.balance==18000&&TransivaHttpRepository.calls==n+2,"old server fallback");TransivaHttpRepository.old=false;
 TransivaHttpRepository.denied=true;r=repo.loadCore(1,5000);
 ck(r.order!=null&&r.balance==null&&CustomerReadError.retryDelay(r.balanceError)==90000,"balance throttled independently");
 View v=new View();CustomerDashboardPresenter x=new CustomerDashboardPresenter(repo,v,1);x.load();DashboardReadExecutor.drain();
 ck(v.orders==1&&v.balanceErrors==1&&v.balances==0,"partial result keeps order live");
 TransivaHttpRepository.denied=false;v=new View();x=new CustomerDashboardPresenter(repo,v,1);x.load();x.refreshAfterCancellation();DashboardReadExecutor.drain();
 ck(v.orders==1&&v.balances==1,"cancel order generation preserves paired balance");
 v=new View();x=new CustomerDashboardPresenter(repo,v,1);x.load();x.pauseDashboard();
 android.os.SystemClock.now+=3*3600*1000L;
 ck(x.resumeDashboard()&&!x.isLoading(),"long background releases visible loading gate");
 x.refresh();DashboardReadExecutor.drain();
 ck(v.orders==1&&v.balances==1,"fresh core loads after sleep without duplicate stale callbacks");
 x.pauseDashboard();android.os.SystemClock.now+=1000;ck(!x.resumeDashboard(),"short activity switch preserves normal loading policy");
 x.destroy();android.os.Handler h=new android.os.Handler(android.os.Looper.getMainLooper());h.removeCallbacksAndMessages(null);
 TransivaHttpRepository.denied=true;v=new View();x=new CustomerDashboardPresenter(repo,v,1);x.load();DashboardReadExecutor.drain();
 TransivaHttpRepository.denied=false;int prior=TransivaHttpRepository.calls;
 android.os.Handler.advance(89000);DashboardReadExecutor.drain();ck(TransivaHttpRepository.calls==prior,"automatic recovery respects Retry-After");
 android.os.Handler.advance(2000);DashboardReadExecutor.drain();ck(v.balances==1&&v.orders==1,"automatic core recovery succeeds without reconnect");
 x.destroy();h.removeCallbacksAndMessages(null);TransivaHttpRepository.denied=true;v=new View();x=new CustomerDashboardPresenter(repo,v,1);x.load();DashboardReadExecutor.drain();
 x.pauseDashboard();prior=TransivaHttpRepository.calls;android.os.Handler.advance(100000);DashboardReadExecutor.drain();ck(TransivaHttpRepository.calls==prior,"background recovery makes no new read");
 x.destroy();TransivaHttpRepository.denied=false;
 SessionManager.id="2";boolean rejected=false;try{repo.loadCore(1,5000);}catch(SecurityException e){rejected=true;}ck(rejected,"account mismatch rejected");
 }}
 ''')
 files=[src/(prefix+i) for i in ['CustomerReadError.java','customer/domain/DashboardState.java','customer/domain/Promo.java','customer/domain/CustomerDashboardRepository.java','customer/presentation/CustomerDashboardContract.java','customer/presentation/CustomerDashboardPresenter.java','customer/data/CustomerDashboardRepositoryImpl.java']]
 jar=root/'tools/reliability/vendor/json-20240303.jar'
 subprocess.run([os.getenv('JAVAC_BIN','javac'),'-cp',str(jar),'-d',str(p/'classes'),*map(str,p.rglob('*.java')),*map(str,files)],check=True)
 subprocess.run([os.getenv('JAVA_BIN','java'),'-cp',os.pathsep.join([str(jar),str(p/'classes')]),'Probe'],check=True)
