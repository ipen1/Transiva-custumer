#!/usr/bin/env python3
"""Compile production classes with controlled Android/transport fixtures. No live server calls."""
from pathlib import Path
import subprocess,tempfile,json,os,shutil
root=Path(__file__).resolve().parent;src=root.parents[1]/'app/src/main/java/com/transiva/app'
for suite,classes,main in [('http',['TransivaHttpRepository','CustomerReadDeadline','CustomerApiClient','NetworkSafetyRules','CustomerTransportSession','CustomerLoadingCoordinator','CustomerRequestCancellation','CustomerReadCachePolicy','SmartTrafficV103'],'HttpSessionProbe'),('poller',['CustomerChatNotificationPoller','CustomerChatNoticeState','CustomerChatPushGuard','FreshChatPush','CustomerChatPreviewFormatter','NetworkSafetyRules','CustomerTransportSession','SmartTrafficV103','RealtimePolicyV120'],'PollerProbe')]:
 with tempfile.TemporaryDirectory(prefix='transiva-session-') as d:
  p=Path(d)
  for name,text in json.loads((root/'session-fixtures'/f'{suite}.json').read_text()).items():
   f=p/name;f.parent.mkdir(parents=True,exist_ok=True);f.write_text(text)
  # Include the production cooldown helper in both host compilation suites.
  clock=p/'android/os/SystemClock.java'
  if not clock.exists():clock.write_text('package android.os;public class SystemClock{public static long elapsedRealtime(){return System.nanoTime()/1000000;}}')
  if suite=='http':
   stub=p/'com/transiva/app/OfflineJsonCache.java';stub.write_text('package com.transiva.app;import android.content.Context;import org.json.JSONObject;class OfflineJsonCache{static JSONObject get(Context c,String k,long t,boolean s){return null;}static String scoped(Context c,String k){return k;}static JSONObject getScoped(Context c,String k,long t,boolean s){return null;}static void putScoped(Context c,String k,JSONObject j){}}')
  if suite=='http':
   probe=p/'com/transiva/app/FullRouteQueryProbe.java'
   probe.write_text("""package com.transiva.app;
public class FullRouteQueryProbe {
 public static void main(String[] args) {
  String base="https://example.test/quote";
  String[] yes={"?full_route_search=1","?quick_checkout=0&full_route_search=1&stops=%5B%5D","?full_route_search=%31"};
  String[] no={"","?full_route_search=0","?not_full_route_search=1","?full_route_search=0&full_route_search=1","?stops=full_route_search%3D1","?full_route_search","?full_route_search=1x","?junk=%"};
  for(String query:yes)if(!TransivaHttpRepository.fullRouteSearchQuery(base+query))throw new AssertionError(query);
  for(String query:no)if(TransivaHttpRepository.fullRouteSearchQuery(base+query))throw new AssertionError(query);
  System.out.println("PASS 11 full-route query scenarios on plain JVM");
 }
}""")
  if suite=='http':
   probe=p/'com/transiva/app/ReadLeaseV122Probe.java'
   probe.write_text("""package com.transiva.app;
import java.lang.reflect.*;import java.net.*;import java.util.concurrent.*;import android.os.SystemClock;
public class ReadLeaseV122Probe {
 static void ck(boolean b,String s){if(!b)throw new AssertionError(s);System.out.println("PASS "+s);}
 public static void main(String[] args)throws Exception{
  Class<?> repo=TransivaHttpRepository.class, lease=Class.forName(repo.getName()+"$ReadLease");
  Method claim=repo.getDeclaredMethod("claimRead",String.class,long.class),release=repo.getDeclaredMethod("releaseRead",String.class,lease),current=repo.getDeclaredMethod("currentRead",String.class,lease);
  claim.setAccessible(true);release.setAccessible(true);current.setAccessible(true);
  long now=SystemClock.elapsedRealtime();
  Object a=claim.invoke(null,"one",now+10000L);
  ck(a!=null&&claim.invoke(null,"one",now+10000L)==null,"concurrent poll is coalesced");
  release.invoke(null,"one",a);
  Object expired=claim.invoke(null,"one",now-1);
  Object b=claim.invoke(null,"one",now+10000L);
  ck(expired!=null&&b!=null&&expired!=b,"expired read lease may be replaced");
  release.invoke(null,"one",expired);
  ck((boolean)current.invoke(null,"one",b),"late old release does not erase new lease");
  ck(!(boolean)current.invoke(null,"one",expired),"stale read is rejected");
  release.invoke(null,"one",b);
  CountDownLatch disconnected=new CountDownLatch(1);
  HttpURLConnection fake=new HttpURLConnection(new URL("https://example.invalid")){public void connect(){} public boolean usingProxy(){return false;} public void disconnect(){disconnected.countDown();}};
  try(CustomerReadDeadline limit=new CustomerReadDeadline(100)){limit.attach(fake);ck(disconnected.await(3,TimeUnit.SECONDS),"deadline disconnects blocked socket off caller thread");}
 }
}""")
  files=list(p.rglob('*.java'))+[src/(name+'.java') for name in classes]
  compiler=[os.environ['JAVAC_BIN']] if os.environ.get('JAVAC_BIN') else (['javac'] if shutil.which('javac') else ['java','--module','jdk.compiler/com.sun.tools.javac.Main'])
  subprocess.run(compiler+['-cp',os.environ['JSON_JAR'],'-d',str(p/'classes'),*map(str,files)],check=True)
  subprocess.run(['java','-cp',str(p/'classes')+os.pathsep+os.environ['JSON_JAR'],'com.transiva.app.'+main],check=True)

  if suite=='http':
   subprocess.run(['java','-cp',str(p/'classes')+os.pathsep+os.environ['JSON_JAR'],'com.transiva.app.FullRouteQueryProbe'],check=True)
   subprocess.run(['java','-cp',str(p/'classes')+os.pathsep+os.environ['JSON_JAR'],'com.transiva.app.ReadLeaseV122Probe'],check=True)
