package me.stellarletter.qqagent;

import java.math.BigDecimal;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/** Small JSON-Schema subset validator for model tool arguments. */
final class JsonSchemaValidator {
    private JsonSchemaValidator() {
    }

    /** Returns null when valid, otherwise a short, safe-to-show error. */
    static String validate(JsonObject schema, JsonObject value) {
        if (schema == null) {
            return null;
        }
        String type = str(schema, "type", "");
        if (!type.isBlank() && !"object".equals(type)) {
            return "tool schema must describe an object";
        }
        JsonObject properties = schema.has("properties") && schema.get("properties").isJsonObject()
                ? schema.getAsJsonObject("properties") : new JsonObject();
        JsonArray required = schema.has("required") && schema.get("required").isJsonArray()
                ? schema.getAsJsonArray("required") : null;
        if (required != null) {
            for (JsonElement item : required) {
                if (item != null && item.isJsonPrimitive() && item.getAsJsonPrimitive().isString()
                        && !value.has(item.getAsString())) {
                    return "missing argument: " + item.getAsString();
                }
            }
        }
        boolean allowAdditional = !schema.has("additionalProperties")
                || !schema.get("additionalProperties").isJsonPrimitive()
                || !schema.getAsJsonPrimitive("additionalProperties").isBoolean()
                || schema.getAsJsonPrimitive("additionalProperties").getAsBoolean();
        for (var entry : value.entrySet()) {
            JsonObject propSchema = properties.has(entry.getKey()) && properties.get(entry.getKey()).isJsonObject()
                    ? properties.getAsJsonObject(entry.getKey()) : null;
            if (propSchema == null) {
                if (!allowAdditional) {
                    return "unexpected argument: " + entry.getKey();
                }
                continue;
            }
            String error = validateValue(propSchema, entry.getValue(), entry.getKey());
            if (error != null) {
                return error;
            }
        }
        return null;
    }

    private static String validateValue(JsonObject schema, JsonElement value, String path) {
        if (schema == null || value == null || value.isJsonNull()) {
            return null;
        }
        String type = str(schema, "type", "");
        if (type.isBlank()) {
            return null;
        }
        return switch (type) {
            case "string" -> isString(value) ? null : path + " must be a string";
            case "boolean" -> value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean()
                    ? null : path + " must be a boolean";
            case "integer" -> isInteger(value) ? null : path + " must be an integer";
            case "number" -> value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber()
                    ? null : path + " must be a number";
            case "object" -> {
                if (!value.isJsonObject()) {
                    yield path + " must be an object";
                }
                String nested = validate(schema, value.getAsJsonObject());
                yield nested == null ? null : path + ": " + nested;
            }
            case "array" -> value.isJsonArray() ? null : path + " must be an array";
            default -> null;
        };
    }

    private static boolean isString(JsonElement value) {
        return value.isJsonPrimitive() && value.getAsJsonPrimitive().isString();
    }

    private static boolean isInteger(JsonElement value) {
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) {
            return false;
        }
        try {
            BigDecimal number = value.getAsBigDecimal();
            return number.stripTrailingZeros().scale() <= 0;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static String str(JsonObject object, String key, String fallback) {
        JsonElement element = object.get(key);
        if (element == null || element.isJsonNull() || !element.isJsonPrimitive()) {
            return fallback;
        }
        try {
            return element.getAsString();
        } catch (RuntimeException e) {
            return fallback;
        }
    }
}
