package com.example.vntv;

public class Channel {
    public final String name;
    public final String url;
    public final String group;

    public Channel(String name, String url, String group) {
        this.name = name;
        this.url = url;
        this.group = group;
    }

    @Override
    public String toString() {
        return name;
    }
}
