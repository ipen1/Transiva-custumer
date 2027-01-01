#!/usr/bin/env python3
"""Actual network monitor with mutable Android default network and missing callbacks."""
from pathlib import Path
import os, subprocess, tempfile
root=Path(__file__).resolve().parents[2]
app=root/'app/src/main/java/com/transiva/app'
files={
'android/content/Context.java':'''package android.content;public class Context{public static final String CONNECTIVITY_SERVICE="connectivity";public final android.net.ConnectivityManager cm=new android.net.ConnectivityManager();public Context getApplicationContext(){return this;}public Object getSystemService(String s){return cm;}}''',
'android/net/Network.java':'package android.net;public class Network{}',
'android/net/NetworkCapabilities.java':'''package android.net;public class NetworkCapabilities{public static final int NET_CAPABILITY_INTERNET=12,NET_CAPABILITY_VALIDATED=16;public boolean internet=true,validated=true;public boolean hasCapability(int c){return c==12?internet:validated;}}''',
'android/net/NetworkRequest.java':'package android.net;public class NetworkRequest{public static class Builder{public Builder addCapability(int c){return this;}public NetworkRequest build(){return new NetworkRequest();}}}',
'android/net/ConnectivityManager.java':'''package android.net;public class ConnectivityManager{public Network active;public NetworkCapabilities caps=new NetworkCapabilities();public int reads;public NetworkCallback callback;public Network getActiveNetwork(){reads++;return active;}public NetworkCapabilities getNetworkCapabilities(Network n){return caps;}public void registerDefaultNetworkCallback(NetworkCallback c){callback=c;}public void registerNetworkCallback(NetworkRequest n,NetworkCallback c){callback=c;}public static class NetworkCallback{public void onAvailable(Network n){}public void onLost(Network n){}public void onCapabilitiesChanged(Network n,NetworkCapabilities c){}}}''',
'android/os/Build.java':'package android.os;public class Build{public static class VERSION{public static int SDK_INT=36;}}',
'android/os/SystemClock.java':'package android.os;public class SystemClock{public static long now=10000;public static long elapsedRealtime(){return now;}}',
'com/transiva/app/TransivaCrashReporter.java':'package com.transiva.app;class TransivaCrashReporter{static void networkStateChanged(String s){}}',
'com/transiva/app/NetworkResumeProbe.java':'''package com.transiva.app;
import android.net.*;import android.os.SystemClock;import android.content.Context;import java.util.*;
class NetworkResumeProbe{
 static int n;static void ck(boolean b,String s){if(!b)throw new AssertionError(s);n++;System.out.println("PASS "+s);}
 public static void main(String[] a){
 Context c=new Context();TransivaNetworkMonitor.install(c);
 List<TransivaNetworkMonitor.State> seen=new ArrayList<>();TransivaNetworkMonitor.addListener(seen::add);
 ck(!TransivaNetworkMonitor.isOnline(),"initial offline");
 int reads=c.cm.reads;for(int i=0;i<50;i++)TransivaNetworkMonitor.isOnline();
 ck(c.cm.reads-reads<=1,"offline fast polls bounded");
 SystemClock.now+=3*3600*1000L;c.cm.active=new Network(); // no callback, as after deep sleep
 TransivaNetworkMonitor.refresh(c);
 ck(TransivaNetworkMonitor.isValidated(),"foreground recovers missed online callback");
 ck(seen.get(seen.size()-1)==TransivaNetworkMonitor.State.VALIDATED,"recovery listener notified");
 c.cm.active=null;c.cm.callback.onLost(new Network());
 ck(!TransivaNetworkMonitor.isOnline(),"actual offline still rejected");
 c.cm.active=new Network();SystemClock.now+=1000;
 ck(TransivaNetworkMonitor.isOnline(),"manual read heals stale offline without foreground callback");
 c.cm.caps.validated=false;TransivaNetworkMonitor.refresh();
 ck(TransivaNetworkMonitor.state()==TransivaNetworkMonitor.State.CONNECTED,"unvalidated network not falsely validated");
 System.out.println("NETWORK RESUME: "+n+" checks PASS");
 }}'''
}
with tempfile.TemporaryDirectory() as t:
 p=Path(t)
 for k,v in files.items():
  f=p/k;f.parent.mkdir(parents=True,exist_ok=True);f.write_text(v)
 subprocess.run([os.getenv('JAVAC_BIN','javac'),'-d',str(p/'classes'),*map(str,p.rglob('*.java')),str(app/'TransivaNetworkMonitor.java')],check=True)
 subprocess.run([os.getenv('JAVA_BIN','java'),'-cp',str(p/'classes'),'com.transiva.app.NetworkResumeProbe'],check=True)
