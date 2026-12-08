package com.transiva.app;

import android.app.Activity;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONObject;

final class TivaSimpelBrief {
    private TivaSimpelBrief() {}

    static void show(Activity activity,JSONObject brief) {
        if (brief==null) return;
        LinearLayout transcript=new LinearLayout(activity);
        transcript.setOrientation(LinearLayout.VERTICAL);
        float density=activity.getResources().getDisplayMetrics().density;
        int gap=Math.round(14*density);
        transcript.setPadding(gap,gap,gap,gap);
        JSONArray messages=brief.optJSONArray("messages");
        if (messages!=null) for (int i=0;i<messages.length();i++) {
            JSONArray line=messages.optJSONArray(i);
            if (line==null || line.length()!=2) continue;
            boolean fromTiva="tiva".equals(line.optString(0));
            TextView row=new TextView(activity);
            row.setText((fromTiva?"Tiva AI":"Customer")+"\n"+line.optString(1));
            row.setTextSize(14);
            boolean dark=CustomerAppSettings.isDarkMode(activity);
            row.setTextColor(!fromTiva?0xFFFFFFFF:dark?0xFFEAF2FC:0xFF15406E);
            row.setPadding(gap,gap/2,gap,gap/2);
            row.setBackground(SimpelChatBubble.background(activity,!fromTiva,dark));
            row.setTextIsSelectable(true);
            LinearLayout.LayoutParams layout=new LinearLayout.LayoutParams(-2,-2);
            layout.gravity=fromTiva?Gravity.START:Gravity.END;
            layout.bottomMargin=gap/2;
            layout.setMarginStart(fromTiva?0:gap);
            layout.setMarginEnd(fromTiva?gap:0);
            transcript.addView(row,layout);
        }
        ScrollView scroll=new ScrollView(activity);
        scroll.addView(transcript);
        new TransivaAlertDialogBuilder(activity)
                .setTitle("Percakapan Tiva AI · "+brief.optString("title"))
                .setView(scroll)
                .setPositiveButton("Tutup",null)
                .show();
    }
}
