package com.transiva.app;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.widget.ImageView;
import android.content.Context;
import java.io.*;
import java.lang.ref.WeakReference;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.TimeUnit;

/** Bounded image download/decode, isolated from transactional API workers. */
public final class RemoteImageLoader {
    private static final long MAX_DOWNLOAD = 20L * 1024L * 1024L;
    // Weak keys; only identity tokens are read on workers, never Android view state.
    private static final java.util.WeakHashMap<ImageView,Object> BINDINGS = new java.util.WeakHashMap<>();
    private static final ImageRequestFanoutV91<Subscriber> REQUESTS=new ImageRequestFanoutV91<>(42,64);
    private static final class Subscriber {
        final WeakReference<ImageView> target;
        final Object binding;
        final Context app;
        final CustomerSessionGuard session;
        final boolean privateMedia;
        Subscriber(ImageView view,Object binding,Context app,CustomerSessionGuard session,boolean privateMedia){
            this.target=new WeakReference<>(view);this.binding=binding;this.app=app;this.session=session;this.privateMedia=privateMedia;
        }
        boolean live(){return stillBound(target,binding);}
        void deliver(Bitmap bitmap){post(target,binding,bitmap,app,session,privateMedia);}
    }
    private static void deliver(ImageRequestFanoutV91.Group<Subscriber> group,Bitmap bitmap){
        for(Subscriber subscriber:REQUESTS.finish(group))if(subscriber.live())subscriber.deliver(bitmap);
    }
    private RemoteImageLoader() { }
    private static boolean stillBound(WeakReference<ImageView> target, Object binding) {
        ImageView current = target.get();
        if (current == null) return false;
        synchronized (BINDINGS) { return BINDINGS.get(current) == binding; }
    }
    public static void loadCenterCrop(ImageView view, String url, int fallback) { load(view, url, fallback, true); }
    public static void loadPreserveScale(ImageView view, String url, int fallback) { load(view, url, fallback, false); }
    private static void load(ImageView view, String url, int fallback, boolean crop) { load(view,url,fallback,crop,true); }
    private static void load(ImageView view, String url, int fallback, boolean crop, boolean retry) {
        if (view == null) return;
        String clean = ImageUrlResolver.resolve(url);
        Context app = view.getContext().getApplicationContext();
        CustomerSessionGuard session=CustomerSessionGuard.capture(app);
        boolean privateMedia=clean.contains("/view_chat_image.php")||clean.contains("/uploads/chat/");
        String namespace=AuthRequestJson.sha256(new SessionManager(app).getUserId()+":"+new SessionManager(app).getToken());
        Object binding = new Object();
        view.setTag(binding); // Invalidate previous work even for rejected private media.
        synchronized (BINDINGS) { BINDINGS.put(view, binding); }
        if(privateMedia && session.account.isEmpty()){view.setImageDrawable(null);return;}
        if (crop) view.setScaleType(ImageView.ScaleType.CENTER_CROP);
        if (fallback != 0) view.setImageResource(fallback); else view.setImageDrawable(null);
        if (clean.isEmpty()) return;
        int edge = CustomerVisualPerformanceV90.imageEdge(view.getWidth(), view.getHeight(),
                crop, Runtime.getRuntime().maxMemory());
        String cacheKey = namespace + ":" + clean + "#sample=" + edge;
        Bitmap memory = ImageMemoryDiskCache.getMemory(cacheKey);
        if (memory != null) { if(!privateMedia||session.matches(app))view.setImageBitmap(memory); return; }
        Subscriber subscriber=new Subscriber(view,binding,app,session,privateMedia);
        ImageRequestFanoutV91.Join<Subscriber> joined=REQUESTS.join(cacheKey,subscriber,Subscriber::live);
        if(joined==null){if(retry)retryVisible(subscriber,url,fallback,crop);return;}
        if(!joined.leader)return;
        ImageRequestFanoutV91.Group<Subscriber> group=joined.group;
        try {
            TransivaImageExecutor.execute(() -> {
                HttpURLConnection c = null; File temporary = null;
                try {
                    if(!REQUESTS.hasLive(group,Subscriber::live))return;
                    if(privateMedia&&!session.matches(app))return;
                    Bitmap cached = ImageMemoryDiskCache.getDisk(app, cacheKey);
                    if (cached != null) { deliver(group,cached); return; }
                    if (!REQUESTS.hasLive(group,Subscriber::live)) return;
                    URL endpoint = new URL(clean);
                    if (!"https".equalsIgnoreCase(endpoint.getProtocol())) return;
                    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
                    int code = 0;
                    for (int hop = 0; hop < 4; hop++) {
                        if (!"https".equalsIgnoreCase(endpoint.getProtocol()) || endpoint.getUserInfo() != null) return;
                        long left = TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime());
                        if (left <= 0L || Thread.currentThread().isInterrupted()) return;
                        c = (HttpURLConnection) endpoint.openConnection();
                        c.setInstanceFollowRedirects(false);
                        // Re-evaluate the origin for every redirect, never forward credentials to a CDN.
                        CustomerApiClient.applySecurity(app, c);
                        if(privateMedia)session.authorize(app,c);
                        c.setConnectTimeout((int)Math.min(7000L,left));
                        c.setReadTimeout((int)Math.min(8000L,left));
                        c.setUseCaches(false); c.setRequestProperty("Accept", "image/*");
                        code = c.getResponseCode();
                        if (code != 301 && code != 302 && code != 303 && code != 307 && code != 308) break;
                        String location = c.getHeaderField("Location");
                        if (location == null || hop == 3) return;
                        URL next = new URL(endpoint, location);
                        c.disconnect(); c = null; endpoint = next;
                    }
                    if (c == null || code < 200 || code >= 300 || c.getContentLength() > MAX_DOWNLOAD) return;
                    temporary = File.createTempFile("transiva-image-", ".download", app.getCacheDir());
                    try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(temporary)) {
                        byte[] buffer = new byte[8192]; long total = 0; int n;
                        while ((n = in.read(buffer)) != -1) {
                            total += n;
                            if (total > MAX_DOWNLOAD || Thread.currentThread().isInterrupted()
                                    || System.nanoTime() > deadline || !REQUESTS.hasLive(group,Subscriber::live)) return;
                            out.write(buffer, 0, n);
                        }
                    }
                    if (!REQUESTS.hasLive(group,Subscriber::live)) return;
                    BitmapFactory.Options options = new BitmapFactory.Options();
                    options.inJustDecodeBounds = true;
                    BitmapFactory.decodeFile(temporary.getAbsolutePath(), options);
                    if (options.outWidth <= 0 || options.outHeight <= 0) return;
                    options.inSampleSize = NetworkSafetyRules.bitmapSample(options.outWidth, options.outHeight,
                            edge, (long) edge * edge);
                    options.inJustDecodeBounds = false;
                    Bitmap bitmap = BitmapFactory.decodeFile(temporary.getAbsolutePath(), options);
                    if (bitmap == null) return;
                    if(privateMedia&&!session.matches(app))return;
                    ImageMemoryDiskCache.put(app, cacheKey, bitmap);
                    deliver(group,bitmap);
                } catch (Exception ignored) {
                } catch (OutOfMemoryError lowMemory) {
                    ImageMemoryDiskCache.clearMemory();
                } finally {
                    if (c != null) c.disconnect();
                    if (temporary != null) temporary.delete();
                    REQUESTS.finish(group); // Removes failed/abandoned groups; never removes a newer leader.
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException busy) {
            for(Subscriber waiting:REQUESTS.finish(group))if(retry)retryVisible(waiting,url,fallback,crop);
        }
    }
    private static void retryVisible(Subscriber sub,String url,int fallback,boolean crop){
        ImageView view=sub.target.get();if(view==null)return;
        view.postDelayed(()->{ImageView current=sub.target.get();if(current!=null&&sub.live()&&current.isShown()&&current.isAttachedToWindow()&&sub.session.matches(sub.app))
            load(current,url,fallback,crop,false);},450L);
    }
    private static void post(WeakReference<ImageView> target, Object binding, Bitmap bitmap, Context app, CustomerSessionGuard session, boolean privateMedia) {
        ImageView view = target.get();
        if (view == null) return;
        view.post(() -> {
            ImageView current = target.get();
            if (privateMedia&&!session.matches(app))return;
            if (current != null && current.getTag() == binding && !bitmap.isRecycled()) current.setImageBitmap(bitmap);
        });
    }
}
