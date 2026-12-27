package com.transiva.benchmark;
import androidx.benchmark.macro.CompilationMode;
import androidx.benchmark.macro.FrameTimingMetric;
import androidx.benchmark.macro.StartupMode;
import androidx.benchmark.macro.StartupTimingMetric;
import androidx.benchmark.macro.junit4.MacrobenchmarkRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import java.util.Arrays;
import kotlin.Unit;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class StartupBenchmark {
    @Rule public MacrobenchmarkRule rule=new MacrobenchmarkRule();
    @Test public void coldStart(){
        rule.measureRepeated("com.transiva.customer",
                Arrays.asList(new StartupTimingMetric(),new FrameTimingMetric()),
                new CompilationMode.None(),StartupMode.COLD,15,
                scope->{scope.pressHome(0L);return Unit.INSTANCE;},
                scope->{scope.startActivityAndWait(intent->Unit.INSTANCE);return Unit.INSTANCE;});
    }
}
