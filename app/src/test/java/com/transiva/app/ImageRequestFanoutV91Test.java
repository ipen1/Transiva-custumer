package com.transiva.app;
import org.junit.Test;
import static org.junit.Assert.*;

public class ImageRequestFanoutV91Test {
    @Test public void identicalKeysShareLeaderAndDeliverBoth(){
        ImageRequestFanoutV91<String> q=new ImageRequestFanoutV91<>(2,3);
        ImageRequestFanoutV91.Join<String> first=q.join("account1:url:64","a",x->true);
        assertTrue(first.leader);
        assertFalse(q.join("account1:url:64","b",x->true).leader);
        assertTrue(q.join("account2:url:64","c",x->true).leader);
        assertEquals(2,q.finish(first.group).size());
        assertEquals(1,q.pending());
    }
    @Test public void cancelledOldLeaderCannotRemoveReplacement(){
        ImageRequestFanoutV91<String> q=new ImageRequestFanoutV91<>(1,2);
        ImageRequestFanoutV91.Group<String> old=q.join("a","old",x->true).group;
        assertFalse(q.hasLive(old,x->false));
        ImageRequestFanoutV91.Group<String> next=q.join("a","new",x->true).group;
        assertEquals(0,q.finish(old).size());
        assertTrue(q.hasLive(next,x->true));
        assertEquals(1,q.finish(next).size());
    }
    @Test public void boundedGroupsAndSubscribers(){
        ImageRequestFanoutV91<String> q=new ImageRequestFanoutV91<>(1,1);
        ImageRequestFanoutV91.Group<String> first=q.join("a","one",x->true).group;
        assertNull(q.join("a","two",x->true));
        assertNull(q.join("b","other",x->true));
        assertFalse(q.join("a","two",x->false).leader);
        assertEquals(1,q.finish(first).size());
        assertEquals(0,q.pending());
    }
}
