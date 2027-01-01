package com.transiva.app;

import android.content.Context;
import android.os.SystemClock;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ThreadLocalRandom;

/** Bounded JSON reads; mutations are never retried without explicit opt-in. */
public final class TransivaHttpRepository {
    private static final int MAX_RESPONSE_BYTES = 4 * 1024 * 1024;
    private static final java.util.LinkedHashMap<String,ReadLease> POLL_IN_FLIGHT=new java.util.LinkedHashMap<>();
    private static final class ReadLease {
        final long until;
        ReadLease(long until){this.until=until;}
    }
    private static synchronized ReadLease claimRead(String key,long until) {
        long now=SystemClock.elapsedRealtime();
        java.util.Iterator<ReadLease> it=POLL_IN_FLIGHT.values().iterator();
        while(it.hasNext())if(it.next().until<=now)it.remove();
        if(POLL_IN_FLIGHT.containsKey(key)||POLL_IN_FLIGHT.size()>=256)return null;
        ReadLease lease=new ReadLease(until);POLL_IN_FLIGHT.put(key,lease);return lease;
    }
    private static synchronized boolean currentRead(String key,ReadLease lease) {
        return POLL_IN_FLIGHT.get(key)==lease&&SystemClock.elapsedRealtime()<lease.until;
    }
    private static synchronized void releaseRead(String key,ReadLease lease){
        if(POLL_IN_FLIGHT.get(key)==lease)POLL_IN_FLIGHT.remove(key);
    }
    public static final class ServerResponseException extends Exception {
        public final int status;
        public final JSONObject response;
        public final long retryAfterMs;
        public ServerResponseException(String message) { this(message, 0); }
        public ServerResponseException(String message, int status) { this(message, status, null); }
        public ServerResponseException(String message, int status, JSONObject response) {
            this(message, status, response, 0L);
        }
        private ServerResponseException(String message, int status, JSONObject response, long retryAfterMs) {
            super(message);
            this.status = status;
            this.response = response;
            this.retryAfterMs = retryAfterMs;
        }
    }
    private TransivaHttpRepository() { }
    public static JSONObject getJson(Context context, String url, int timeoutMs) throws Exception {
        return measuredRead(context, url, timeoutMs, 1, false);
    }
    public static JSONObject getJsonOnce(Context context, String url, int timeoutMs) throws Exception {
        return measuredRead(context, url, timeoutMs, 0, false);
    }
    /** End-to-end limit for foreground reads, including DNS, headers and the response body. */
    public static JSONObject getJsonWithin(Context context, String url, int budgetMs) throws Exception {
        long started = SystemClock.elapsedRealtime();
        boolean success = false;
        try (CustomerReadDeadline limit = new CustomerReadDeadline(budgetMs)) {
            JSONObject result = request(context, "GET", url, null, budgetMs, 0, null,
                    CustomerTransportSession.capture(context), limit);
            success = result.optBoolean("success", false);
            return result;
        } finally {
            try { CustomerPerformanceMetrics.load(context, CustomerPerformanceMetrics.readCategory(url), started, success); }
            catch (Exception ignored) { }
        }
    }

    public static JSONObject getJsonFresh(Context c,String url,int timeout)throws Exception{return measuredRead(c,url,timeout,1,true);}
    public static String catalogCacheUrl(String url){
        String value=url.replaceAll("([?&])refresh=[^&]*&?","$1");
        return value.endsWith("?")||value.endsWith("&")?value.substring(0,value.length()-1):value;
    }
    public static JSONObject cachedCatalog(Context c,String url){
        if(CustomerReadCachePolicy.ttl(url)<=0)return null;
        return OfflineJsonCache.get(c,"read:"+catalogCacheUrl(url),300000L,false);
    }
    private static JSONObject measuredRead(Context context, String url, int timeoutMs, int retries,boolean fresh) throws Exception {
        long started = SystemClock.elapsedRealtime(); boolean success = false;
        try {
            CustomerTransportSession session=CustomerTransportSession.capture(context);
            long ttl=CustomerReadCachePolicy.ttl(url);
            String cacheKey=ttl>0?OfflineJsonCache.scoped(context,"read:"+catalogCacheUrl(url)):null;
            if(ttl>0&&!fresh){JSONObject cached=OfflineJsonCache.getScoped(context,cacheKey,ttl,false);if(cached!=null){session.check(context);success=true;return cached;}}
            String lease=SmartTrafficV103.poll(url)&&NetworkSafetyRules.maySendCredentials(url)?session.pollKey(url):null;
            // Retain the existing total read budget (two socket windows), but
            // now actively cancel the socket when that budget expires.
            try(CustomerReadDeadline limit=new CustomerReadDeadline(2*Math.max(3000,Math.min(30000,timeoutMs)))){
                ReadLease claim=lease==null?null:claimRead(lease,limit.endAt);
                if(lease!=null&&claim==null)throw new ServerResponseException("Pemeriksaan sedang berlangsung.",503,null,500L);
                try {
                    JSONObject result=request(context,"GET",url,null,timeoutMs,retries,null,session,limit);
                    if(lease!=null&&!currentRead(lease,claim))throw new java.net.SocketTimeoutException("Pembacaan kedaluwarsa");
                    session.check(context);
                    if(ttl>0&&result.optBoolean("success",false))OfflineJsonCache.putScoped(context,cacheKey,result);
                    success=result.optBoolean("success",true);return result;
                } finally {if(lease!=null)releaseRead(lease,claim);}
            }
        }
        finally { if(!success&&!Thread.currentThread().isInterrupted())CustomerLoadingCoordinator.reportFailure();try { CustomerPerformanceMetrics.load(context, CustomerPerformanceMetrics.readCategory(url), started, success); } catch (Throwable ignored) { } }
    }
    /** Quote-only recovery. These endpoints never create or charge an order.
     * The snapshot, account and total deadline stay fixed across both attempts. */
    static boolean fullRouteSearchQuery(String url) {
        try {
            String query = new java.net.URI(url).getRawQuery();
            if (query != null) for (String part : query.split("&")) {
                int eq = part.indexOf('=');
                String key = eq < 0 ? part : part.substring(0, eq);
                if ("full_route_search".equals(java.net.URLDecoder.decode(key, "UTF-8")))
                    return eq >= 0 && "1".equals(java.net.URLDecoder.decode(part.substring(eq + 1), "UTF-8"));
            }
        } catch (Exception ignored) { /* Invalid URL is handled by the existing request path. */ }
        return false;
    }
    static final int CHECKOUT_ORDER_TIMEOUT_MS=40000;
    static JSONObject checkoutQuote(Context context,String url,JSONObject body)throws Exception {
        return checkoutQuote(context,url,body,CustomerTransportSession.capture(context));
    }
    static JSONObject checkoutQuote(Context context,String url,JSONObject body,CustomerTransportSession owner)throws Exception {
        return checkoutQuote(context,url,body,owner,SystemClock.elapsedRealtime());
    }
    static JSONObject checkoutQuote(Context context,String url,JSONObject body,CustomerTransportSession owner,long enqueuedAt)throws Exception {
        if(!isQuoteEndpoint(url,body))throw new IllegalArgumentException("Quote endpoint required");
        final boolean full=body!=null?body.optBoolean("full_route_search",false):fullRouteSearchQuery(url);
        final int timeout=full?39000:19000;
        long quoteStarted=Math.min(SystemClock.elapsedRealtime(),enqueuedAt);boolean quoteSuccess=false;
        try(CustomerReadDeadline limit=new CustomerReadDeadline(full?42000:23000)){
            for(int attempt=0;;attempt++){
                owner.check(context);
                try{
                    JSONObject result=request(context,body==null?"GET":"POST",url,body,timeout,0,null,owner,limit);
                    // Old server versions return transient route errors as HTTP 200/400.
                    if(!result.optBoolean("success",false)&&isTransientQuote(result)&&attempt==0){
                        quoteBackoff(limit,0);continue;
                    }
                    quoteSuccess=result.optBoolean("success",false);return result;
                }catch(ServerResponseException e){
                    if(attempt!=0||e.status==429||e.retryAfterMs>5000
                            ||!(NetworkSafetyRules.retryableStatus(e.status)||(e.status==400&&isTransientQuote(e.response))))throw e;
                    quoteBackoff(limit,e.retryAfterMs);
                }catch(IOException|org.json.JSONException e){
                    if(attempt!=0||e instanceof javax.net.ssl.SSLException||Thread.currentThread().isInterrupted())throw e;
                    quoteBackoff(limit,0);
                }
            }
        }finally{try{
            String kind=body==null?"send_quote":"ride_quote";
            CustomerPerformanceMetrics.load(context,kind,quoteStarted,quoteSuccess);
            reportQuoteSample(context,owner,kind,body==null?"send":body.optString("route_origin","unknown"),SystemClock.elapsedRealtime()-quoteStarted,quoteSuccess);
        }catch(Throwable ignored){}}

    }
    private static final java.util.concurrent.atomic.AtomicInteger QUOTE_SAMPLE_COUNT=new java.util.concurrent.atomic.AtomicInteger();
    private static final java.util.concurrent.ScheduledExecutorService QUOTE_METRICS=
            java.util.concurrent.Executors.newSingleThreadScheduledExecutor(r->{Thread t=new Thread(r,"quote-metrics");t.setDaemon(true);return t;});
    private static final Object METRIC_LOCK=new Object();
    private static final java.util.ArrayList<JSONObject> METRIC_BATCH=new java.util.ArrayList<>();
    private static CustomerTransportSession metricOwner;private static boolean metricScheduled;
    private static void reportQuoteSample(Context context,CustomerTransportSession owner,String kind,String routeOrigin,long ms,boolean ok){
        int count=QUOTE_SAMPLE_COUNT.getAndIncrement();if(count>=40||count%4!=0||!owner.matches(context))return;
        Context app=context.getApplicationContext();
        try{
            JSONObject sample=new JSONObject().put("category",kind).put("route_origin",routeOrigin).put("duration_ms",Math.max(0,Math.min(120000,ms))).put("success",ok);
            synchronized(METRIC_LOCK){
                if(!owner.matches(app))return;
                if(metricOwner==null||!metricOwner.matches(app)){METRIC_BATCH.clear();metricOwner=owner;}
                if(METRIC_BATCH.size()<6)METRIC_BATCH.add(sample);
                if(!metricScheduled){metricScheduled=true;QUOTE_METRICS.schedule(()->flushQuoteMetrics(app),4,java.util.concurrent.TimeUnit.SECONDS);}
            }
        }catch(Exception ignored){}
    }
    private static void flushQuoteMetrics(Context app){
        final java.util.ArrayList<JSONObject> batch;final CustomerTransportSession owner;
        synchronized(METRIC_LOCK){
            metricScheduled=false;owner=metricOwner;batch=new java.util.ArrayList<>(METRIC_BATCH);METRIC_BATCH.clear();metricOwner=null;
        }
        if(owner==null||batch.isEmpty()||!owner.matches(app))return;
        try{
            owner.check(app);
            // Top-level first sample remains compatible with older servers.
            JSONObject data=new JSONObject(batch.get(0).toString());
            if(batch.size()>1){org.json.JSONArray samples=new org.json.JSONArray();for(JSONObject sample:batch)samples.put(sample);data.put("samples",samples);}
            postJson(app,"https://transiva.my.id/server/smart_ecosystem_device_metrics_v110.php",data,3000,owner);
        }catch(Exception ignored){}
    }
    static boolean isQuoteEndpoint(String url,JSONObject body){
        if(!NetworkSafetyRules.maySendCredentials(url))return false;
        try{
            String path=new java.net.URI(url).getPath();
            return body==null?"/server/calculatePickupOngkir.php".equals(path):"/server/ride_payment_quote.php".equals(path);
        }catch(Exception e){return false;}
    }
    static boolean isTransientQuote(JSONObject response){
        if(response==null)return false;
        String code=response.optString("error_code","");
        return "ROUTE_PROVIDER_UNAVAILABLE".equals(code)||"ROUTE_BUSY".equals(code)||"ROUTE_CACHE_UNAVAILABLE".equals(code)||"ROUTE_SNAPSHOT_CHANGED".equals(code)||"ROUTE_DATABASE_BUSY".equals(code);
    }
    private static void quoteBackoff(CustomerReadDeadline limit,long serverDelay)throws Exception{
        long remainingMs=limit.endAt-SystemClock.elapsedRealtime();
        long delay=Math.max(serverDelay,(remainingMs>6000?350L:180L)+ThreadLocalRandom.current().nextLong(200));
        if(SystemClock.elapsedRealtime()+delay+1000>=limit.endAt)throw new java.net.SocketTimeoutException("Waktu permintaan tarif habis");
        Thread.sleep(delay);
    }
    static JSONObject tripStatusRead(Context context,String url,JSONObject body,int timeoutMs)throws Exception {
        if(!NetworkSafetyRules.maySendCredentials(url)||!"/server/check_order_status.php".equals(new java.net.URI(url).getPath()))
            throw new IllegalArgumentException("Trip status endpoint required");
        // This read endpoint can trigger server-owned dispatch housekeeping; do not replay the POST.
        long cooldown=SmartTrafficV103.endpointRemaining(url);
        if(cooldown>0)throw new ServerResponseException("Server meminta jeda.",503,null,cooldown);
        try(CustomerReadDeadline limit=new CustomerReadDeadline(Math.max(5000,Math.min(25000,timeoutMs)))){
            return request(context,"POST",url,body,timeoutMs,0,null,CustomerTransportSession.capture(context),limit);
        }
    }
    public static JSONObject postJson(Context context, String url, JSONObject body, int timeoutMs) throws Exception {
        return request(context, "POST", url, body, timeoutMs, 0, null);
    }
    public static JSONObject postJsonIdempotent(Context context, String url, JSONObject body,
                                               int timeoutMs, String key) throws Exception {
        if (key == null || key.trim().isEmpty()) throw new IllegalArgumentException("idempotencyKey required");
        return request(context, "POST", url, body, timeoutMs, 1, key.trim());
    }
    static JSONObject getJsonOnce(Context context,String url,int timeoutMs,CustomerTransportSession owner)throws Exception {
        try(CustomerReadDeadline limit=new CustomerReadDeadline(2*Math.max(3000,Math.min(30000,timeoutMs)))){
            return request(context,"GET",url,null,timeoutMs,0,null,owner,limit);
        }
    }
    static JSONObject postJson(Context context,String url,JSONObject body,int timeoutMs,CustomerTransportSession owner)throws Exception {
        return request(context,"POST",url,body,timeoutMs,0,null,owner);
    }
    private static JSONObject request(Context context,String method,String url,JSONObject body,int timeoutMs,int retries,String key)throws Exception {
        return request(context,method,url,body,timeoutMs,retries,key,CustomerTransportSession.capture(context));
    }
    private static JSONObject request(Context context, String method, String url, JSONObject body,
                                      int timeoutMs, int retries, String key,CustomerTransportSession owner) throws Exception {
        return request(context, method, url, body, timeoutMs, retries, key, owner, null);
    }

    private static JSONObject request(Context context, String method, String url, JSONObject body,
                                      int timeoutMs, int retries, String key, CustomerTransportSession owner,
                                      CustomerReadDeadline limit) throws Exception {
        owner.check(context);
        int maxSocket=(limit!=null&&isQuoteEndpoint(url,body))?47000:key!=null&&NetworkSafetyRules.maySendCredentials(url)?40000:30000;
        int socketTimeout = Math.max(3000, Math.min(maxSocket, timeoutMs));
        long deadline = limit == null ? SystemClock.elapsedRealtime() + socketTimeout * 2L : limit.endAt;
        for (int attempt = 0; ; attempt++) {
            checkCancelled(deadline);
            owner.check(context);
            if (!TransivaNetworkMonitor.isOnline()) {CustomerLoadingCoordinator.reportFailure();throw new java.net.UnknownHostException("Perangkat sedang offline");}
            HttpURLConnection c = null;
            long started = SystemClock.elapsedRealtime();
            try {
                if("GET".equals(method)&&NetworkSafetyRules.maySendCredentials(url)&&SmartTrafficV103.poll(url)&&SmartTrafficV103.endpointRemaining(url)>0)
                    throw new ServerResponseException("Server meminta jeda.",503,null,SmartTrafficV103.endpointRemaining(url));
                c = CustomerApiClient.open(context, url);
                if (limit != null) limit.attach(c);
                owner.pin(context,c);
                CustomerLoadingCoordinator.attach(c);
                CustomerRequestCancellation.attach(c);
                c.setRequestMethod(method);
                c.setConnectTimeout(remaining(deadline, socketTimeout));
                c.setReadTimeout(remaining(deadline, socketTimeout));
                if (key != null) {
                    c.setRequestProperty("Idempotency-Key", key);
                    c.setRequestProperty("X-Idempotency-Key", key);
                }
                if (body != null) {
                    c.setDoOutput(true);
                    c.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
                    byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
                    c.setFixedLengthStreamingMode(bytes.length);
                    try (OutputStream out = c.getOutputStream()) { out.write(bytes); }
                }
                int code = c.getResponseCode();
                TransivaCrashReporter.recordHttpStatus(code, method, url, SystemClock.elapsedRealtime() - started);
                c.setReadTimeout(remaining(deadline, socketTimeout));
                String raw = read(code >= 200 && code < 300 ? c.getInputStream() : c.getErrorStream(), deadline);
                if (limit != null) checkCancelled(deadline);
                owner.check(context);
                if((code==401||code==403)&&NetworkSafetyRules.maySendCredentials(url)) {
                    // Login changes and logout application are serialized on the UI thread.
                    new android.os.Handler(android.os.Looper.getMainLooper()).post(()->{
                        if(owner.matches(context))CustomerApiClient.handleSessionResponse(context,code,raw);
                    });
                }
                owner.check(context);
                if (code >= 200 && code < 300) {JSONObject response=new JSONObject(raw.isEmpty()?"{}":raw);if(response.optBoolean("success",true)&&NetworkSafetyRules.maySendCredentials(url)&&SmartTrafficV103.poll(url)){SmartTrafficV103.recovered(url);SmartTrafficV103.observe(c,code,0,"",url);}if(!response.optBoolean("success",true))CustomerLoadingCoordinator.reportFailure();return response;}
                String message = "Server belum dapat memproses permintaan (" + code + ").";
                JSONObject errorBody = null;
                try { errorBody = new JSONObject(raw); message = errorBody.optString("message", message); } catch (Exception ignored) { }
                long cooldown = code == 429 || code == 503 ? retryAfter(c, errorBody) : 0L;
                if(NetworkSafetyRules.maySendCredentials(url))SmartTrafficV103.observe(c,code,errorBody==null?0:errorBody.optInt("retry_after",0),errorBody==null?"":errorBody.optString("code",""),url);
                throw new ServerResponseException(message, code, errorBody, cooldown);
            } catch (ServerResponseException error) {
                // Do not let a generic catch accidentally retry 401/403/404/429.
                if (attempt >= retries || error.retryAfterMs>0 || !NetworkSafetyRules.retryableStatus(error.status)) {CustomerLoadingCoordinator.reportFailure();throw error;}
            } catch (IOException error) {
                if (limit != null && SystemClock.elapsedRealtime() >= deadline)
                    throw new java.net.SocketTimeoutException("Waktu permintaan habis");
                TransivaCrashReporter.recordNetworkFailure(error, method, url);
                if (Thread.currentThread().isInterrupted() || error instanceof javax.net.ssl.SSLException
                        || attempt >= retries) {if(!Thread.currentThread().isInterrupted())CustomerLoadingCoordinator.reportFailure();throw error;}
            } finally { if (c != null) { CustomerLoadingCoordinator.detach(c); CustomerRequestCancellation.detach(c); if (limit != null) limit.detach(c); c.disconnect(); } }
            checkCancelled(deadline);
            long delay = 220L + ThreadLocalRandom.current().nextLong(60L, 181L);
            if (SystemClock.elapsedRealtime() + delay >= deadline) throw new java.net.SocketTimeoutException("Waktu permintaan habis");
            try { Thread.sleep(delay); }
            catch (InterruptedException e) { Thread.currentThread().interrupt(); throw e; }
        }
    }
    private static long retryAfter(HttpURLConnection connection, JSONObject body) {
        long seconds = body == null ? 0L : body.optLong("retry_after", 0L);
        String header = connection.getHeaderField("Retry-After");
        if (header != null) {
            try { seconds = Math.max(seconds, Long.parseLong(header.trim())); }
            catch (NumberFormatException ignored) { } // The Transiva server sends delta seconds.
        }
        return Math.max(0L, Math.min(seconds, Long.MAX_VALUE / 2000L)) * 1000L;
    }

    private static int remaining(long deadline, int cap) throws java.net.SocketTimeoutException {
        long value = deadline - SystemClock.elapsedRealtime();
        if (value <= 0L) throw new java.net.SocketTimeoutException("Waktu permintaan habis");
        return (int) Math.max(1L, Math.min(value, cap));
    }
    private static void checkCancelled(long deadline) throws Exception {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException("Request cancelled");
        remaining(deadline, 30000);
    }
    private static String read(InputStream in, long deadline) throws Exception {
        if (in == null) return "";
        try (InputStream input = in; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192]; int n;
            while ((n = input.read(buffer)) != -1) {
                checkCancelled(deadline);
                if (out.size() + n > MAX_RESPONSE_BYTES) throw new IllegalStateException("Respons server terlalu besar");
                out.write(buffer, 0, n);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }
}
