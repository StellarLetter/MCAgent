package me.stellarletter.mcagent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.google.gson.JsonObject;

class RequestQQBindToolTest {
    @TempDir
    Path tempDir;

    @Test
    void generatesReceiptThenReportsBoundPlayers() throws Exception {
        QQBindStore store = QQBindStore.load(tempDir, () -> 1_000_000L);
        RequestQQBindTool tool = new RequestQQBindTool(store);
        AgentRequest request = new AgentRequest("message-1", "group-1", "member-1", "小明", "绑定我的游戏账号");

        assertEquals("request_qq_bind", tool.spec().name());
        assertTrue(tool.availableFor(request));
        assertFalse(tool.availableFor(new AgentRequest("message-2", AgentRequest.GAME_GROUP_ID,
                "00000000-0000-0000-0000-00000000000a", "Steve", "绑定账号")));
        JsonObject first = tool.invoke(new JsonObject(), new ToolContext(null, request));
        assertFalse(first.get("bound").getAsBoolean());
        assertEquals(0, first.getAsJsonArray("bound_players").size());
        String receipt = first.get("receipt").getAsString();
        assertEquals(8, receipt.length());
        assertTrue(first.get("instruction").getAsString().contains("/mcagent bind " + receipt));

        store.bind(receipt, UUID.fromString("00000000-0000-0000-0000-00000000000a"), "Steve");

        JsonObject second = tool.invoke(new JsonObject(), new ToolContext(null, request));
        assertTrue(second.get("bound").getAsBoolean());
        assertEquals("Steve", second.getAsJsonArray("bound_players").get(0).getAsString());
        String nextReceipt = second.get("receipt").getAsString();
        assertTrue(second.get("instruction").getAsString().contains("/mcagent bind " + nextReceipt));
    }
}
