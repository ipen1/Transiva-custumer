package com.transiva.app;
import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.content.Context;
import android.view.View;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class RuntimeCompatibilityV91Test {
    @Test public void minifiedRegistrationAndDynamicAssets(){
        Instrumentation i=InstrumentationRegistry.getInstrumentation();
        Context c=i.getTargetContext();
        for(String name:new String[]{"map_pickup_pin","map_destination_pin","map_motor_top","tier_gold","ts_48","transiva_logo"}){
            assertTrue("Missing "+name,c.getResources().getIdentifier(name,"drawable",c.getPackageName())!=0);
        }
        assertTrue(c.getResources().getIdentifier("google_web_client_id","string",c.getPackageName())!=0);
        Activity a=i.startActivitySync(new Intent(c,RegisterActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try{
            i.waitForIdleSync();
            i.runOnMainSync(()->{
                View root=a.findViewById(android.R.id.content);
                assertNotNull(root);
                assertTrue(root.getWidth()>0&&root.getHeight()>0);
            });
        }finally{i.runOnMainSync(a::finish);}
    }
}
