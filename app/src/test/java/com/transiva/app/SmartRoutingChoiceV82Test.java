package com.transiva.app;
import org.junit.Test;
import static org.junit.Assert.*;
public class SmartRoutingChoiceV82Test {
    @Test public void manualSelectionSurvivesDisplayTtlButNeverCrossesPins(){
        long[] now={1000};
        SmartRoutingQuote.Choice c=new SmartRoutingQuote.Choice(()->now[0]);
        c.set("motor|pins","default");
        now[0]+=300001;
        assertEquals("",c.get("motor|pins"));
        assertEquals("default",c.requestedChoice("motor|pins"));
        assertEquals("",c.requestedChoice("car|pins"));
        assertEquals("",c.requestedChoice("motor|other"));
        c.clear();
        assertEquals("",c.requestedChoice("motor|pins"));
    }
}
