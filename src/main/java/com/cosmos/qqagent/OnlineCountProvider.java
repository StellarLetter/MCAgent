package com.cosmos.qqagent;

@FunctionalInterface
public interface OnlineCountProvider {
    int onlineCount() throws Exception;
}
