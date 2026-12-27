package com.transiva.benchmark;
import androidx.benchmark.macro.junit4.BaselineProfileRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import kotlin.Unit;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class StartupProfile {
    @Rule public BaselineProfileRule rule=new BaselineProfileRule();
    @Test public void collect(){
        rule.collect("com.transiva.customer",8,3,"transiva-v91",true,true,
                ruleName->ruleName.contains("Lcom/transiva/app/"),
                scope->{scope.pressHome(0L);scope.startActivityAndWait(intent->Unit.INSTANCE);return Unit.INSTANCE;});
    }
}
