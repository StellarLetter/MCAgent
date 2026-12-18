package me.stellarletter.qqagent;

@FunctionalInterface
public interface ReplySender {
    void sendGroupMessage(String groupOpenId, String content, String messageId, int msgSeq) throws Exception;
}
