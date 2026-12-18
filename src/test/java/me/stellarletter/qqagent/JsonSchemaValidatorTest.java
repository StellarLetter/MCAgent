package me.stellarletter.qqagent;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonObject;

class JsonSchemaValidatorTest {
    @Test
    void validatesObjectPropertiesAndTypes() {
        JsonObject schema = new JsonObject();
        schema.addProperty("type", "object");
        JsonObject properties = new JsonObject();
        JsonObject count = new JsonObject();
        count.addProperty("type", "integer");
        properties.add("count", count);
        schema.add("properties", properties);
        schema.addProperty("additionalProperties", false);

        JsonObject valid = new JsonObject();
        valid.addProperty("count", 3);
        assertNull(JsonSchemaValidator.validate(schema, valid));

        JsonObject wrongType = new JsonObject();
        wrongType.addProperty("count", "three");
        assertNotNull(JsonSchemaValidator.validate(schema, wrongType));

        JsonObject extra = new JsonObject();
        extra.addProperty("other", 1);
        assertNotNull(JsonSchemaValidator.validate(schema, extra));
    }
}
