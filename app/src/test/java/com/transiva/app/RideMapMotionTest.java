package com.transiva.app;
import org.junit.Test;
import static org.junit.Assert.*;
public class RideMapMotionTest {
    @Test public void stableDriverKeyAcrossPolls(){
        assertEquals(RideMapMotion.driverKey("51","","u",1,2),RideMapMotion.driverKey("51","","u",3,4));
        assertEquals("id:12",RideMapMotion.driverKey("0","12","x",1,2));
        assertEquals("user:x",RideMapMotion.driverKey("null","0","x",1,2));
        assertNotEquals(RideMapMotion.driverKey("","","",1,2),RideMapMotion.driverKey("","","",3,4));
    }
    @Test public void anglesTurnThroughShortestArc(){
        assertEquals(20d,RideMapMotion.shortestTurn(350,10),0.001);
        assertEquals(-20d,RideMapMotion.shortestTurn(10,350),0.001);
        assertEquals(0d,RideMapMotion.firstBearing(Double.NaN,-1,360),0.001);
        assertTrue(Double.isNaN(RideMapMotion.firstBearing(-1,361,Double.NaN)));
    }
    @Test public void datelineDoesNotTravelAroundWorld(){
        assertEquals(-180d,RideMapMotion.longitudeAt(179,-179,.5),.001);
        assertEquals(-179d,RideMapMotion.longitudeAt(179,-179,1),.001);
    }
    @Test public void durationBoundedAndLargeJumpSnaps(){
        assertEquals(0,RideMapMotion.durationMs(800,15000));
        assertEquals(0,RideMapMotion.durationMs(20,60000));
        assertEquals(0,RideMapMotion.durationMs(.3,15000));
        assertTrue(RideMapMotion.durationMs(20,15000)>=650);
        assertTrue(RideMapMotion.durationMs(600,15000)<=3600);
    }
    @Test public void accessLineOnlyForMeaningfulGap(){
        assertFalse(RideMapMotion.needsAccessLine(.8));
        assertTrue(RideMapMotion.needsAccessLine(15));
        assertFalse(RideMapMotion.needsAccessLine(Double.NaN));
    }
    @Test public void projectionFindsMiddleOfSparseRoadSegment(){
        double[][] road={{-0.9,119.8},{-0.9,119.82},{-0.92,119.82}};
        assertEquals(.5,RideMapMotion.routeProjection(road,-0.901,119.81,0),.001);
    }
    @Test public void projectionNeverRewindsEarlierStop(){
        double[][] road={{1,119},{1,120},{1,121}};
        assertEquals(1.5,RideMapMotion.routeProjection(road,1,119.3,1.5),.001);
    }
    @Test public void projectionHandlesDatelineAndRepeatedVertices(){
        double[][] road={{1,179},{1,179},{1,-179}};
        assertEquals(1.5,RideMapMotion.routeProjection(road,1,180,0),.001);
    }
    @Test public void bearingEasingIsBoundedAndSymmetric(){
        assertEquals(0,RideMapMotion.smoothHeading(0),0);
        assertEquals(.5,RideMapMotion.smoothHeading(.5),.001);
        assertEquals(1,RideMapMotion.smoothHeading(1),0);
    }
}
