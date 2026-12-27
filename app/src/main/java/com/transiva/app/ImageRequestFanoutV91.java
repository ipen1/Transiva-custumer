package com.transiva.app;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Bounded request fan-out; one leader performs a download for each session/URL/size key. */
final class ImageRequestFanoutV91<T> {
    interface Live<T> { boolean live(T subscriber); }
    static final class Group<T> {
        final String key;
        final List<T> subscribers=new ArrayList<>();
        Group(String key) { this.key=key; }
    }
    static final class Join<T> {
        final Group<T> group;
        final boolean leader;
        Join(Group<T> group, boolean leader) {this.group=group;this.leader=leader;}
    }
    private final Map<String,Group<T>> groups=new HashMap<>();
    private final int maxGroups, maxSubscribers;
    ImageRequestFanoutV91(int maxGroups,int maxSubscribers) {
        if(maxGroups<1||maxSubscribers<1)throw new IllegalArgumentException("limits");
        this.maxGroups=maxGroups;this.maxSubscribers=maxSubscribers;
    }
    synchronized Join<T> join(String key,T subscriber,Live<T> live) {
        Group<T> group=groups.get(key);
        if(group!=null){
            prune(group,live);
            if(group.subscribers.size()>=maxSubscribers)return null;
            group.subscribers.add(subscriber);
            return new Join<>(group,false);
        }
        if(groups.size()>=maxGroups)return null;
        group=new Group<>(key); group.subscribers.add(subscriber); groups.put(key,group);
        return new Join<>(group,true);
    }
    synchronized boolean hasLive(Group<T> group,Live<T> live) {
        if(groups.get(group.key)!=group)return false;
        prune(group,live);
        if(!group.subscribers.isEmpty())return true;
        groups.remove(group.key);return false;
    }
    synchronized List<T> finish(Group<T> group) {
        if(groups.get(group.key)!=group)return new ArrayList<>();
        groups.remove(group.key);return new ArrayList<>(group.subscribers);
    }
    private void prune(Group<T> group,Live<T> live){
        for(int i=group.subscribers.size()-1;i>=0;i--)if(!live.live(group.subscribers.get(i)))group.subscribers.remove(i);
    }
    synchronized int pending(){return groups.size();}
}
