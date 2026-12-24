package com.transiva.app;

import android.app.AlertDialog;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Point;
import android.graphics.Typeface;
import android.view.View;
import com.google.android.gms.maps.GoogleMap;
import com.google.android.gms.maps.Projection;
import com.google.android.gms.maps.model.BitmapDescriptor;
import com.google.android.gms.maps.model.BitmapDescriptorFactory;
import com.google.android.gms.maps.model.Marker;
import com.google.android.gms.maps.model.MarkerOptions;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.HashMap;

/** Visual merchant grouping only. Original markers/actions/coordinates and pickup logic stay intact. */
final class MerchantMapClusters {
    interface Icons { BitmapDescriptor get(int resource,int width,int height); }
    private static final class Entry {
        final Marker marker;final int resource;final String name;int size=-1;
        Entry(Marker m,int r,String n){marker=m;resource=r;name=n;}
    }
    private static final class Group {
        final Point center;final List<Entry> entries=new ArrayList<>();
        Group(Point p){center=p;}
    }
    private final View host; private final GoogleMap map; private final Icons icons;
    private final Map<Marker,Entry> merchants=new LinkedHashMap<>();
    private final List<Marker> clusters=new ArrayList<>();
    private final Map<String,BitmapDescriptor> counts=new HashMap<>();
    private final Runnable refresh=this::refresh;
    private boolean closed;
    MerchantMapClusters(View host,GoogleMap map,Icons icons){this.host=host;this.map=map;this.icons=icons;}
    void add(Marker m,int resource,String name){
        if(closed||m==null||resource==0)return;
        merchants.put(m,new Entry(m,resource,name));schedule();
    }
    void schedule(){if(!closed){host.removeCallbacks(refresh);host.postDelayed(refresh,100);}}
    void clear(){host.removeCallbacks(refresh);clearClusters();merchants.clear();}
    void close(){closed=true;clear();counts.clear();}
    private void clearClusters(){for(Marker m:clusters)try{m.remove();}catch(RuntimeException ignored){}clusters.clear();}
    private void refresh(){
        if(closed||merchants.isEmpty()||host.getWidth()==0||host.getHeight()==0)return;
        clearClusters();
        float z=map.getCameraPosition().zoom,density=host.getResources().getDisplayMetrics().density;
        int band=z<15.5f?0:z<17.5f?1:2;
        int w=band==0?24:band==1?28:32,h=band==0?32:band==1?37:42;
        int radius=Math.max(16,Math.round(42*density));
        Projection projection=map.getProjection();
        Map<Long,List<Group>> grid=new HashMap<>();
        List<Group> groups=new ArrayList<>();
        for(Entry e:merchants.values()){
            if(e.size!=band){e.marker.setIcon(icons.get(e.resource,w,h));e.size=band;}
            Point p=projection.toScreenLocation(e.marker.getPosition());
            if(band==2||p.x<-radius||p.y<-radius||p.x>host.getWidth()+radius||p.y>host.getHeight()+radius){
                if(!e.marker.isVisible())e.marker.setVisible(true);continue;
            }
            int cx=(int)Math.floor(p.x/(double)radius),cy=(int)Math.floor(p.y/(double)radius);
            Group chosen=null;long best=(long)radius*radius+1;
            for(int dy=-1;dy<=1;dy++)for(int dx=-1;dx<=1;dx++){
                List<Group> local=grid.get(key(cx+dx,cy+dy));if(local==null)continue;
                for(Group g:local){long x=(long)p.x-g.center.x,y=(long)p.y-g.center.y,dist=x*x+y*y;
                    if(dist<best){best=dist;chosen=g;}}
            }
            if(chosen==null){
                chosen=new Group(p);groups.add(chosen);long k=key(cx,cy);
                List<Group> local=grid.get(k);if(local==null){local=new ArrayList<>();grid.put(k,local);}local.add(chosen);
            }
            chosen.entries.add(e);
        }
        boolean dark=CustomerAppSettings.isDarkMode(host.getContext());
        for(Group group:groups){
            if(group.entries.size()==1){group.entries.get(0).marker.setVisible(true);continue;}
            Entry first=group.entries.get(0);
            Marker marker=map.addMarker(new MarkerOptions().position(first.marker.getPosition()).anchor(.5f,.5f)
                    .zIndex(1.5f).icon(countIcon(group.entries.size(),dark,density)).title(group.entries.size()+" merchant"));
            if(marker==null){for(Entry e:group.entries)e.marker.setVisible(true);continue;}
            for(Entry e:group.entries)e.marker.setVisible(false);
            clusters.add(marker);
            final List<Entry> choices=new ArrayList<>(group.entries);
            marker.setTag((Runnable)()->showChoices(choices));
        }
    }
    private void showChoices(List<Entry> choices){
        if(closed)return;
        String[] names=new String[choices.size()];
        for(int i=0;i<names.length;i++)names[i]=choices.get(i).name;
        new AlertDialog.Builder(host.getContext()).setTitle("Merchant di area ini")
                .setItems(names,(dialog,index)->{
                    if(closed)return;Entry selected=choices.get(index);
                    if(!merchants.containsKey(selected.marker))return;
                    Object action=selected.marker.getTag();
                    if(action instanceof Runnable)((Runnable)action).run();
                    else selected.marker.showInfoWindow();
                }).setNegativeButton("Tutup",null).show();
    }
    private BitmapDescriptor countIcon(int count,boolean dark,float density){
        String text=count>99?"99+":String.valueOf(count),key=text+":"+dark;
        BitmapDescriptor existing=counts.get(key);if(existing!=null)return existing;
        int size=Math.max(24,Math.round(36*density));Bitmap b=Bitmap.createBitmap(size,size,Bitmap.Config.ARGB_8888);
        Canvas c=new Canvas(b);Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(dark?0xff8bbcff:Color.WHITE);c.drawCircle(size/2f,size/2f,size/2f-1,p);
        p.setColor(0xff1769ed);c.drawCircle(size/2f,size/2f,size/2f-3*density,p);
        p.setColor(Color.WHITE);p.setTextAlign(Paint.Align.CENTER);p.setTypeface(Typeface.DEFAULT_BOLD);p.setTextSize((text.length()>2?11:14)*density);
        c.drawText(text,size/2f,size/2f-(p.ascent()+p.descent())/2,p);
        BitmapDescriptor icon=BitmapDescriptorFactory.fromBitmap(b);b.recycle();counts.put(key,icon);return icon;
    }
    private static long key(int x,int y){return ((long)x<<32)^(y&0xffffffffL);}
}
