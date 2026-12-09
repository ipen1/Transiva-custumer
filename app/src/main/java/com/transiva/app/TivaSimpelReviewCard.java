package com.transiva.app;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.text.NumberFormat;
import java.util.Locale;

final class TivaSimpelReviewCard {
    private static final Locale ID=new Locale("id","ID");
    private final Activity activity;
    private final LinearLayout card;
    private final boolean dark;
    private final String ink, secondary, outline, surface, accent;

    TivaSimpelReviewCard(Activity activity,LinearLayout parent,String title,String subtitle) {
        this.activity=activity;
        dark=CustomerAppSettings.isDarkMode(activity);
        ink=dark?"#F1F6FF":"#10294A";
        secondary=dark?"#B6CAE2":"#49637C";
        outline=dark?"#324861":"#E0E8F3";
        surface=dark?"#17273B":"#FFFFFF";
        accent=dark?"#A5C8FF":"#075BC8";
        card=column();
        card.setPadding(dp(14),dp(12),dp(14),dp(12));
        card.setBackground(CustomerUiPrimitives.roundStroke(activity,surface,outline,dp(20),1));
        card.setElevation(dp(2));
        card.addView(text(title,19,ink,true));
        TextView caption=text(subtitle,13,secondary,false);
        caption.setPadding(0,dp(2),0,dp(9));
        card.addView(caption);
        LinearLayout.LayoutParams layout=new LinearLayout.LayoutParams(-1,-2);
        layout.bottomMargin=dp(8);
        parent.addView(card,layout);
    }

    LinearLayout view() { return card; }

    void point(String title,String address,int number,boolean first,boolean last,Runnable edit,boolean stopMenu) {
        LinearLayout row=new LinearLayout(activity);
        row.setMinimumHeight(dp(56));
        row.setGravity(Gravity.CENTER_VERTICAL);
        // The marker matches the final measured height, including multi-line text with large fonts.
        row.addView(new RouteMarker(number,first,last),new LinearLayout.LayoutParams(dp(30),-1));
        LinearLayout labels=column();
        labels.setPadding(dp(8),dp(5),dp(6),dp(5));
        labels.addView(text(title,14,ink,true));
        TextView place=text(shortAddress(address),13,secondary,false);
        place.setMaxLines(2);
        place.setEllipsize(TextUtils.TruncateAt.END);
        labels.addView(place);
        labels.setContentDescription(title+". "+address);
        labels.setOnClickListener(v->new TransivaAlertDialogBuilder(activity).setTitle(title)
                .setView(fullAddress(address)).setPositiveButton("Tutup",null).show());
        row.addView(labels,new LinearLayout.LayoutParams(0,-2,1));
        if (edit!=null) row.addView(iconButton(stopMenu?R.drawable.ic_tiva_stop_menu:R.drawable.ic_checkout_edit,
                (stopMenu?"Opsi ":"Ubah ")+title,edit),new LinearLayout.LayoutParams(dp(48),dp(48)));
        card.addView(row,new LinearLayout.LayoutParams(-1,-2));
    }

    private View fullAddress(String address) {
        android.widget.ScrollView scroll=new android.widget.ScrollView(activity);
        TextView body=text(address,15,ink,false);
        body.setTextIsSelectable(true);
        body.setPadding(dp(22),dp(7),dp(22),dp(7));
        scroll.addView(body);
        return scroll;
    }

    private ImageButton iconButton(int drawable,String description,Runnable click) {
        ImageButton button=new ImageButton(activity);
        button.setImageResource(drawable);
        button.setImageTintList(ColorStateList.valueOf(android.graphics.Color.parseColor(accent)));
        button.setContentDescription(description);
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x26106ED7),
                CustomerUiPrimitives.roundStroke(activity,surface,outline,dp(13),1),null));
        button.setPadding(dp(10),dp(10),dp(10),dp(10));
        button.setOnClickListener(v->click.run());
        return button;
    }

    void divider() {
        View line=new View(activity);
        line.setBackgroundColor(android.graphics.Color.parseColor(outline));
        LinearLayout.LayoutParams rule=new LinearLayout.LayoutParams(-1,dp(1));
        rule.topMargin=dp(9);
        rule.bottomMargin=dp(8);
        card.addView(line,rule);
    }

    void money(String title,long amount,boolean total) {
        LinearLayout row=new LinearLayout(activity);
        row.setGravity(Gravity.TOP);
        row.setPadding(0,dp(3),0,dp(3));
        TextView label=text(title,total?15:13,total?ink:secondary,total);
        label.setPadding(0,0,dp(8),0);
        row.addView(label,new LinearLayout.LayoutParams(0,-2,1));
        TextView value=text("Rp "+NumberFormat.getIntegerInstance(ID).format(amount),total?15:13,ink,total);
        value.setGravity(Gravity.END);
        value.setMaxWidth(Math.round(activity.getResources().getDisplayMetrics().widthPixels*.36f));
        row.addView(value,new LinearLayout.LayoutParams(-2,-2));
        card.addView(row);
    }

    void note(String copy) {
        TextView label=text(copy,12,secondary,false);
        label.setPadding(0,dp(3),0,0);
        card.addView(label);
    }

    void detail(String title,String copy,Runnable edit) {
        divider();
        card.addView(text(title,14,ink,true));
        TextView body=text(copy,14,secondary,false);
        body.setTextIsSelectable(true);
        card.addView(body);
        if (edit!=null) link("Ubah "+title.toLowerCase(ID),edit);
    }

    void link(String name,Runnable click) {
        TextView action=text(name,14,accent,true);
        action.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);
        action.setMinimumHeight(dp(48));
        action.setBackground(new RippleDrawable(ColorStateList.valueOf(0x26106ED7),
                CustomerUiPrimitives.round(surface,dp(10)),null));
        action.setOnClickListener(v->click.run());
        card.addView(action);
    }

    void pointAction(String name,TivaPointStyle style,Runnable click) {
        android.widget.Button button=new android.widget.Button(activity);
        button.setAllCaps(false);
        button.setText(name);
        button.setTypeface(null,android.graphics.Typeface.BOLD);
        TivaActionStyle.apply(activity,button,style.start,style.accent,R.drawable.ic_checkout_pin);
        button.setOnClickListener(v->click.run());
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-1,-2);
        params.topMargin=dp(5);
        card.addView(button,params);
    }

    static String shortAddress(String raw) {
        if (raw==null) return "";
        String address=raw.trim().replaceAll("\\s+"," ");
        String[] parts=address.split(",\\s*",3);
        // Keep a latitude/longitude fallback together and omit a repeated administrative suffix.
        if (parts.length<3) return address;
        return parts[0]+" · "+parts[1];
    }

    private TextView text(String value,int sp,String color,boolean bold) {
        return CustomerUiPrimitives.text(activity,value,sp,color,bold);
    }

    private LinearLayout column() {
        LinearLayout frame=new LinearLayout(activity);
        frame.setOrientation(LinearLayout.VERTICAL);
        return frame;
    }

    private int dp(int value) { return CustomerUiPrimitives.dp(activity,value); }

    private final class RouteMarker extends View {
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path shape=new Path();
        private final int number;
        private final boolean first,last;

        RouteMarker(int number,boolean first,boolean last) {
            super(activity);
            this.number=number;
            this.first=first;
            this.last=last;
            setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override protected void onDraw(Canvas canvas) {
            float x=getWidth()/2f, y=getHeight()/2f, unit=getResources().getDisplayMetrics().density;
            paint.setColor(dark?0xFF48698E:0xFFAFCDF6);
            paint.setStrokeWidth(unit*2);
            canvas.drawLine(x,first?y:0,x,last?y:getHeight(),paint);
            paint.setColor((number==0?TivaPointStyle.PICKUP:number<0?TivaPointStyle.DELIVERY:TivaPointStyle.STOP).accent);
            canvas.drawCircle(x,y,unit*12,paint);
            paint.setColor(0xFFFFFFFF);
            if (number>0) {
                paint.setTextSize(unit*12);
                paint.setTextAlign(Paint.Align.CENTER);
                paint.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
                canvas.drawText(Integer.toString(number),x,y-(paint.ascent()+paint.descent())/2,paint);
            } else if (number==0) {
                shape.reset();
                shape.moveTo(x,y+unit*8);
                shape.cubicTo(x-unit*12,y-unit*6,x+unit*12,y-unit*6,x,y+unit*8);
                canvas.drawPath(shape,paint);
                paint.setColor(0xFF087C5C);
                canvas.drawCircle(x,y-unit,unit*2,paint);
            } else {
                canvas.drawRect(x-unit*4,y-unit*6,x-unit*2,y+unit*7,paint);
                canvas.drawRect(x-unit*2,y-unit*6,x+unit*6,y+unit,paint);
            }
        }
    }
}
