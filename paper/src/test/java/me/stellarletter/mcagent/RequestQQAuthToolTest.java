package me.stellarletter.mcagent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.google.gson.JsonObject;

class RequestQQAuthToolTest {
    @TempDir
    Path tempDir;

    @Test
    void createsReceiptThenReportsAlreadyAuthenticatedAfterApproval() throws Exception {
        QQAuthStore store = QQAuthStore.load(tempDir, () -> 1_000_000L);
        RequestQQAuthTool tool = new RequestQQAuthTool(store);
        AgentRequest request = new AgentRequest("message-1", "group-1", "member-1", "小明", "帮我认证");

        assertEquals("request_qq_auth", tool.spec().name());
        assertTrue(tool.availableFor(request));
        assertFalse(tool.availableFor(new AgentRequest("message-2", AgentRequest.GAME_GROUP_ID,
                "00000000-0000-0000-0000-00000000000a", "Steve", "帮我认证")));
        JsonObject first = tool.invoke(new JsonObject(), new ToolContext(null, request));
        assertFalse(first.get("authenticated").getAsBoolean());
        String receipt = first.get("receipt").getAsString();
        assertTrue(first.get("instruction").getAsString().contains("/mcagent auth " + receipt));

        store.approve(receipt, null);

        JsonObject second = tool.invoke(new JsonObject(), new ToolContext(null, request));
        assertTrue(second.get("authenticated").getAsBoolean());
        assertEquals("admin", second.get("role").getAsString());
        assertEquals("管理员", second.get("role_label").getAsString());
    }
}
