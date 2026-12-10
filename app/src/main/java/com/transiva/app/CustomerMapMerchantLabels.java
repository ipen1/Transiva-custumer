package com.transiva.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Point;
import android.graphics.RectF;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.View;

import com.google.android.gms.maps.GoogleMap;
import com.google.android.gms.maps.Projection;
import com.google.android.gms.maps.model.LatLng;
import com.google.android.gms.maps.model.Marker;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

final class CustomerMapMerchantLabels extends View {
    private final Map<Marker,String> names = new LinkedHashMap<>();
    private final Supplier<GoogleMap> maps;
    private final Supplier<List<LatLng>> route;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final float density;

    CustomerMapMerchantLabels(Context context, Supplier<GoogleMap> maps, Supplier<List<LatLng>> route) {
        super(context);
        this.maps = maps;
        this.route = route;
        density = getResources().getDisplayMetrics().density;
        text.setTextSize(11 * getResources().getDisplayMetrics().scaledDensity);
        text.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    void add(Marker marker,String name) { names.put(marker,name); invalidate(); }
    void clear() { names.clear(); invalidate(); }

    @Override protected void onDraw(Canvas canvas) {
        GoogleMap map = maps.get();
        if (map == null || names.isEmpty()) return;
        Projection projection = map.getProjection();
        List<RectF> occupied = new ArrayList<>();
        Map<Point,String> visible = new LinkedHashMap<>();
        for (Map.Entry<Marker,String> entry : names.entrySet()) {
            Point pin = projection.toScreenLocation(entry.getKey().getPosition());
            if (pin.x < 0 || pin.x > getWidth() || pin.y < 0 || pin.y > getHeight()) continue;
            visible.put(pin, entry.getValue());
            occupied.add(new RectF(pin.x-17*density,pin.y-43*density,pin.x+17*density,pin.y+2*density));
        }
        List<LatLng> points = route.get();
        List<Point> road = new ArrayList<>();
        int stride = Math.max(1,points.size()/100);
        for (int i=0;i<points.size();i+=stride) road.add(projection.toScreenLocation(points.get(i)));
        if (points.size()>1 && (points.size()-1)%stride!=0) road.add(projection.toScreenLocation(points.get(points.size()-1)));
        float maxWidth = Math.min(144*density,getWidth()*.40f);
        if (maxWidth <= 12*density) return;
        for (Map.Entry<Point,String> entry : visible.entrySet()) {
            Point pin = entry.getKey();
            String label = TextUtils.ellipsize(entry.getValue(),text,maxWidth-12*density,TextUtils.TruncateAt.END).toString();
            if (label.isEmpty()) continue;
            float width = text.measureText(label)+12*density;
            float height = Math.max(22*density,text.descent()-text.ascent()+5*density);
            boolean right = preferRight(pin,road);
            RectF box = candidate(pin,width,height,right);
            if (!free(box,occupied)) box=candidate(pin,width,height,!right);
            if (!free(box,occupied)) continue;
            occupied.add(box);
            paint.setColor(0xf7f7f3ff);
            canvas.drawRoundRect(box,7*density,7*density,paint);
            text.setColor(0xff19264a);
            canvas.drawText(label, box.left+6*density, box.centerY()-(text.ascent()+text.descent())/2, text);
        }
    }

    private RectF candidate(Point pin,float w,float h,boolean right) {
        float x = right ? pin.x+19*density : pin.x-19*density-w;
        float y = pin.y-25*density-h/2;
        return new RectF(x,y,x+w,y+h);
    }

    private boolean free(RectF box,List<RectF> used) {
        if (box.left<4*density || box.right>getWidth()-4*density || box.top<4*density || box.bottom>getHeight()-14*density) return false;
        RectF padded = new RectF(box);
        padded.inset(-2*density,-2*density);
        for (RectF other:used) if (RectF.intersects(padded,other)) return false;
        return true;
    }

    private boolean preferRight(Point pin,List<Point> road) {
        double closest = Math.pow(100*density,2), x = getWidth()/2d;
        for (int i=1;i<road.size();i++) {
            Point a=road.get(i-1), b=road.get(i);
            double dx=b.x-a.x,dy=b.y-a.y,length=dx*dx+dy*dy;
            if (length==0) continue;
            double t=Math.max(0,Math.min(1,((pin.x-a.x)*dx+(pin.y-a.y)*dy)/length));
            double qx=a.x+t*dx,qy=a.y+t*dy,d=(pin.x-qx)*(pin.x-qx)+(pin.y-qy)*(pin.y-qy);
            if(d<closest){closest=d;x=qx;}
        }
        return pin.x>=x;
    }
}
