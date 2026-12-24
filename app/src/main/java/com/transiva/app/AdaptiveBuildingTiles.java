package com.transiva.app;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.LruCache;
import com.google.android.gms.maps.model.Tile;
import com.google.android.gms.maps.model.TileProvider;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PushbackInputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.zip.GZIPInputStream;

/** Transparent real building polygons from OpenFreeMap/OpenStreetMap. No user/order data.
 * Reuses parent source tiles for high zoom; no camera listeners or changes to Google routing. */
final class AdaptiveBuildingTiles implements TileProvider {
    private static final int SIZE=512, MIN_ZOOM=14, MAX_ZOOM=22, SOURCE_MAX=14;
    private static final String ROOT="https://tiles.openfreemap.org/planet/latest/";
    private static final Semaphore NETWORK=new Semaphore(3);
    private static final Object[] STRIPES=new Object[16];
    static {for(int i=0;i<STRIPES.length;i++)STRIPES[i]=new Object();}
    private static final class Entry {
        final BuildingMvt.Data data;final long expires;
        Entry(BuildingMvt.Data data){this.data=data;expires=android.os.SystemClock.elapsedRealtime()+30*60*1000L;}
    }
    private static final LruCache<String,Entry> CACHE=new LruCache<String,Entry>(420000){
        @Override protected int sizeOf(String key,Entry value){return Math.max(1000,value.data.points);}
    };
    private final boolean dark;
    AdaptiveBuildingTiles(boolean dark){this.dark=dark;}
    @Override public Tile getTile(int x,int y,int z) {
        if(z<MIN_ZOOM||z>MAX_ZOOM||x<0||y<0||x>=(1<<z)||y>=(1<<z))return NO_TILE;
        int source=Math.min(z,SOURCE_MAX),shift=z-source,scale=1<<shift;
        int px=x>>shift,py=y>>shift;
        try {
            BuildingMvt.Data data=load(source,px,py);
            if(data==null)return null;
            if(data.shapes.isEmpty())return NO_TILE;
            return render(data,x-px*scale,y-py*scale,scale,z);
        } catch(InterruptedException e){Thread.currentThread().interrupt();return null;}
        catch(IOException|RuntimeException e){return null;}
    }
    private static BuildingMvt.Data load(int z,int x,int y)throws IOException,InterruptedException {
        String key=z+"/"+x+"/"+y;
        synchronized(STRIPES[(key.hashCode()&0x7fffffff)%STRIPES.length]){
            Entry cached=CACHE.get(key);
            if(cached!=null&&cached.expires>android.os.SystemClock.elapsedRealtime())return cached.data;
            if(!NETWORK.tryAcquire(1500,TimeUnit.MILLISECONDS))return null;
            HttpURLConnection connection=null;
            try {
                connection=(HttpURLConnection)new URL(ROOT+key+".pbf").openConnection();
                connection.setConnectTimeout(3500);connection.setReadTimeout(4500);
                connection.setInstanceFollowRedirects(false);
                connection.setRequestProperty("User-Agent","Transiva-Customer/SmartMaps");
                connection.setRequestProperty("Accept","application/vnd.mapbox-vector-tile, application/x-protobuf");
                int status=connection.getResponseCode();
                BuildingMvt.Data data;
                if(status==404||status==204)data=BuildingMvt.parse(new byte[0]);
                else if(status==200){
                    try(PushbackInputStream body=new PushbackInputStream(connection.getInputStream(),2)){
                        int a=body.read(),b=body.read();if(b>=0)body.unread(b);if(a>=0)body.unread(a);
                        InputStream in=a==31&&b==139?new GZIPInputStream(body):body;
                        ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buf=new byte[8192];
                        for(int n;(n=in.read(buf))!=-1;){if(out.size()+n>BuildingMvt.MAX_BYTES)throw new IOException("tile size");out.write(buf,0,n);}
                        data=BuildingMvt.parse(out.toByteArray());
                    }
                }else return null;
                CACHE.put(key,new Entry(data));return data;
            } finally {if(connection!=null)connection.disconnect();NETWORK.release();}
        }
    }
    private Tile render(BuildingMvt.Data data,int ox,int oy,int scale,int z){
        double unit=(double)data.extent/scale;
        double left=ox*unit,top=oy*unit,right=left+unit,bottom=top+unit;
        float factor=(float)(SIZE/unit);double margin=3/factor;
        Bitmap bitmap=null;Canvas canvas=null;
        Paint fill=new Paint(Paint.ANTI_ALIAS_FLAG),edge=new Paint(Paint.ANTI_ALIAS_FLAG);
        // At the native detail level use a translucent roof tint so 3D sides remain visible.
        fill.setColor(dark?(z>=17?0xc98ca7bc:0xe387a5bb):(z>=17?0xd9ffffff:0xf5ffffff));
        edge.setColor(dark?0xdd20394f:0xcc71867d);
        edge.setStyle(Paint.Style.STROKE);edge.setStrokeWidth(z<=15?0.8f:1.5f);
        edge.setStrokeJoin(Paint.Join.ROUND);
        try {
            for(BuildingMvt.Shape shape:data.shapes){
                if(shape.maxX<left-margin||shape.minX>right+margin||shape.maxY<top-margin||shape.minY>bottom+margin)continue;
                Path path=new Path();path.setFillType(Path.FillType.EVEN_ODD);
                for(int[] ring:shape.rings){
                    path.moveTo((float)((ring[0]-left)*factor),(float)((ring[1]-top)*factor));
                    for(int i=2;i<ring.length;i+=2)path.lineTo((float)((ring[i]-left)*factor),(float)((ring[i+1]-top)*factor));
                    path.close();
                }
                if(bitmap==null){bitmap=Bitmap.createBitmap(SIZE,SIZE,Bitmap.Config.ARGB_8888);canvas=new Canvas(bitmap);}
                canvas.drawPath(path,fill);canvas.drawPath(path,edge);
            }
            if(bitmap==null)return NO_TILE;
            ByteArrayOutputStream png=new ByteArrayOutputStream();if(!bitmap.compress(Bitmap.CompressFormat.PNG,100,png))return null;
            return new Tile(SIZE,SIZE,png.toByteArray());
        }finally{if(bitmap!=null)bitmap.recycle();}
    }
}
