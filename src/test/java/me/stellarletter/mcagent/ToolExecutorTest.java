package me.stellarletter.mcagent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonObject;

class ToolExecutorTest {
    @Test
    void executesValidNoArgumentToolAndReturnsData() {
        AtomicInteger calls = new AtomicInteger();
        AgentTool tool = tool(calls, false);
        ToolExecutor executor = executor(List.of(tool), Runnable::run, Duration.ofSeconds(1));

        ToolResult result = executor.execute(new ToolCall("id-1", "echo", "{}"), request());

        assertTrue(result.ok());
        assertEquals(1, calls.get());
        assertEquals(1, result.data().get("count").getAsInt());
    }

    @Test
    void rejectsUnexpectedArgumentWithoutInvokingTool() {
        AtomicInteger calls = new AtomicInteger();
        ToolExecutor executor = executor(List.of(tool(calls, false)), Runnable::run, Duration.ofSeconds(1));

        ToolResult result = executor.execute(new ToolCall("id-2", "echo", "{\"extra\":1}"), request());

        assertFalse(result.ok());
        assertTrue(result.error().contains("unexpected argument"));
        assertEquals(0, calls.get());
    }

    @Test
    void rejectsUnknownToolAndMalformedJson() {
        ToolExecutor executor = executor(List.of(tool(new AtomicInteger(), false)), Runnable::run, Duration.ofSeconds(1));

        ToolResult unknown = executor.execute(new ToolCall("id-3", "missing", "{}"), request());
        assertFalse(unknown.ok());
        assertTrue(unknown.error().contains("unknown tool"));

        ToolResult malformed = executor.execute(new ToolCall("id-4", "echo", "{"), request());
        assertFalse(malformed.ok());
        assertTrue(malformed.error().contains("JSON"));
    }

    @Test
    void toolExceptionBecomesErrorResult() {
        ToolExecutor executor = executor(List.of(tool(new AtomicInteger(), true)), Runnable::run, Duration.ofSeconds(1));

        ToolResult result = executor.execute(new ToolCall("id-5", "echo", "{}"), request());

        assertFalse(result.ok());
        assertTrue(result.error().contains("execution failed"));
    }

    @Test
    void toolTimeoutBecomesErrorResult() {
        ExecutorService workers = Executors.newSingleThreadExecutor();
        try {
            AgentTool slow = new AgentTool() {
                @Override
                public ToolSpec spec() {
                    return ToolExecutorTest.spec();
                }

                @Override
                public JsonObject invoke(JsonObject args, ToolContext context) throws Exception {
                    Thread.sleep(300);
                    return new JsonObject();
                }
            };
            ToolExecutor executor = executor(List.of(slow), workers, Duration.ofMillis(50));

            ToolResult result = executor.execute(new ToolCall("id-6", "echo", "{}"), request());

            assertFalse(result.ok());
            assertTrue(result.error().contains("timed out"));
        } finally {
            workers.shutdownNow();
        }
    }

    @Test
    void offServerThreadToolRunsWithoutSchedulingOnServerExecutor() {
        AtomicBoolean scheduled = new AtomicBoolean();
        AgentTool tool = new AgentTool() {
            @Override
            public ToolSpec spec() {
                return ToolExecutorTest.spec();
            }

            @Override
            public JsonObject invoke(JsonObject args, ToolContext context) {
                return new JsonObject();
            }

            @Override
            public boolean runsOnServerThread() {
                return false;
            }
        };
        ToolExecutor executor = new ToolExecutor(new ToolRegistry(List.of(tool)), null,
                serverExecutor -> scheduled.set(true), Duration.ofSeconds(1));

        ToolResult result = executor.execute(new ToolCall("id-7", "echo", "{}"), request());

        assertTrue(result.ok());
        assertFalse(scheduled.get());
    }

    @Test
    void offServerThreadIllegalArgumentExceptionBecomesInvalidArgumentsError() {
        AgentTool tool = new AgentTool() {
            @Override
            public ToolSpec spec() {
                return ToolExecutorTest.spec();
            }

            @Override
            public JsonObject invoke(JsonObject args, ToolContext context) {
                throw new IllegalArgumentException("bad memory args");
            }

            @Override
            public boolean runsOnServerThread() {
                return false;
            }
        };
        ToolExecutor executor = new ToolExecutor(new ToolRegistry(List.of(tool)), null,
                serverExecutor -> {
                    throw new AssertionError("must not schedule");
                }, Duration.ofSeconds(1));

        ToolResult result = executor.execute(new ToolCall("id-8", "echo", "{}"), request());

        assertFalse(result.ok());
        assertTrue(result.error().contains("invalid arguments"));
    }

    @Test
    void toolUnavailableForThisRoundIsRejectedWithoutInvoking() {
        AtomicInteger calls = new AtomicInteger();
        AgentTool tool = new AgentTool() {
            @Override
            public ToolSpec spec() {
                return ToolExecutorTest.spec();
            }

            @Override
            public JsonObject invoke(JsonObject args, ToolContext context) {
                calls.incrementAndGet();
                return new JsonObject();
            }

            @Override
            public boolean availableFor(AgentRequest request) {
                return false;
            }
        };
        ToolExecutor executor = executor(List.of(tool), Runnable::run, Duration.ofSeconds(1));

        ToolResult result = executor.execute(new ToolCall("id-9", "echo", "{}"), request());

        assertFalse(result.ok());
        assertTrue(result.error().contains("not available"));
        assertEquals(0, calls.get());
    }

    private static ToolExecutor executor(List<AgentTool> tools, java.util.concurrent.Executor serverExecutor,
                                         Duration timeout) {
        return new ToolExecutor(new ToolRegistry(tools), null, serverExecutor, timeout);
    }

    private static AgentTool tool(AtomicInteger calls, boolean throwsOnInvoke) {
        return new AgentTool() {
            @Override
            public ToolSpec spec() {
                return ToolExecutorTest.spec();
            }

            @Override
            public JsonObject invoke(JsonObject args, ToolContext context) throws Exception {
                calls.incrementAndGet();
                if (throwsOnInvoke) {
                    throw new IllegalStateException("boom");
                }
                JsonObject data = new JsonObject();
                data.addProperty("count", 1);
                return data;
            }
        };
    }

    private static ToolSpec spec() {
        JsonObject schema = new JsonObject();
        schema.addProperty("type", "object");
        schema.add("properties", new JsonObject());
        schema.addProperty("additionalProperties", false);
        return new ToolSpec("echo", "test tool", schema, true);
    }

    private static AgentRequest request() {
        return new AgentRequest("message-1", "group-1", "member-1", "小明", "test");
    }
}
