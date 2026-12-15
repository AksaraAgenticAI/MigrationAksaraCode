package my.aksara.nativeapp

import my.aksara.nativeapp.core.mcp.McpArgumentSchema
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertThrows
import org.junit.Test

class McpArgumentSchemaTest {
    @Test fun rootObjectReferenceWithValidationSiblings(){
        val schema=JSONObject().put("\$ref","#/\$defs/Root")
            .put("\$defs",JSONObject().put("Root",JSONObject("""{"type":"object","properties":{"name":{"type":"string"}}}""")))
            .put("required",JSONArray().put("name"))
        McpArgumentSchema.validateSchema(schema)
        McpArgumentSchema.validate(JSONObject("""{"name":"fixture"}"""),schema)
        assertThrows(IllegalArgumentException::class.java){McpArgumentSchema.validate(JSONObject(),schema)}
    }

    @Test fun standardUntypedNestedConstraints(){
        val schema=JSONObject("""{"type":"object","properties":{"metadata":{},"name":{"minLength":2}}}""")
        McpArgumentSchema.validateSchema(schema)
        McpArgumentSchema.validate(JSONObject("""{"metadata":{"id":123},"name":"abc"}"""),schema)
        assertThrows(IllegalArgumentException::class.java){McpArgumentSchema.validate(JSONObject("""{"name":"a"}"""),schema)}
    }

    @Test fun localDefinitionsAndAdditionalCommonConstraintsAreValidated(){
        val schema=JSONObject().put("type","object").put("properties",JSONObject().put("items",
            JSONObject().put("\$ref","#/\$defs/Values"))).put("\$defs",JSONObject().put("Values",
            JSONObject("""{"type":"array","uniqueItems":true,"items":{"type":"integer","multipleOf":2}}""")))
        McpArgumentSchema.validate(JSONObject("""{"items":[2,4]}"""),schema)
        assertThrows(IllegalArgumentException::class.java){McpArgumentSchema.validate(JSONObject("""{"items":[2,2]}"""),schema)}
        assertThrows(IllegalArgumentException::class.java){McpArgumentSchema.validate(JSONObject("""{"items":[3]}"""),schema)}
        val recursive=JSONObject().put("type","object").put("properties",JSONObject().put("value",JSONObject().put("\$ref","#/\$defs/Loop")))
            .put("\$defs",JSONObject().put("Loop",JSONObject().put("\$ref","#/\$defs/Loop")))
        assertThrows(IllegalArgumentException::class.java){McpArgumentSchema.validateSchema(recursive)}
    }

    @Test fun formConvertsTypesAndRetainsRequiredValidation() {
        val schema = JSONObject("""{"type":"object","required":["libraryId"],"properties":{"libraryId":{"type":"string"},"count":{"type":"integer"},"flag":{"type":"boolean"},"filter":{"type":"object"}}}""")
        val args = McpArgumentSchema.fromFields(schema, mapOf("libraryId" to "/org/repo", "count" to "2", "flag" to "true", "filter" to "{}"))
        org.junit.Assert.assertEquals("/org/repo", args.getString("libraryId"))
        org.junit.Assert.assertEquals(2, args.getInt("count"))
        org.junit.Assert.assertTrue(args.getBoolean("flag"))
        McpArgumentSchema.validate(args, schema)
        assertThrows(IllegalArgumentException::class.java) { McpArgumentSchema.validate(McpArgumentSchema.fromFields(schema, emptyMap()), schema) }
        assertThrows(IllegalArgumentException::class.java) { McpArgumentSchema.fromFields(schema, mapOf("flag" to "invalid")) }
    }

    @Test fun acceptsTypedRequiredAndNestedArguments() {
        val schema = JSONObject()
            .put("type", "object")
            .put("required", JSONArray().put("query"))
            .put("properties", JSONObject()
                .put("query", JSONObject().put("type", "string").put("minLength", 2))
                .put("limit", JSONObject().put("type", "integer").put("minimum", 1).put("maximum", 10))
                .put("options", JSONObject().put("type", "object")
                    .put("properties", JSONObject().put("lang", JSONObject().put("type", "string")))
                    .put("additionalProperties", false)))
        McpArgumentSchema.validate(
            JSONObject().put("query", "hello").put("limit", 5)
                .put("options", JSONObject().put("lang", "ms")),
            schema
        )
    }

    @Test fun rejectsMissingRequiredAndUnexpectedProperties() {
        val schema = JSONObject().put("type", "object")
            .put("required", JSONArray().put("query"))
            .put("properties", JSONObject().put("query", JSONObject().put("type", "string")))
            .put("additionalProperties", false)
        assertThrows(IllegalArgumentException::class.java) {
            McpArgumentSchema.validate(JSONObject(), schema)
        }
        assertThrows(IllegalArgumentException::class.java) {
            McpArgumentSchema.validate(JSONObject().put("query", "hello").put("shell", "id"), schema)
        }
    }

    @Test fun rejectsTypeAndNumericRangeViolations() {
        val schema = JSONObject().put("type", "object").put("properties", JSONObject()
            .put("count", JSONObject().put("type", "integer").put("minimum", 1).put("maximum", 5)))
        assertThrows(IllegalArgumentException::class.java) {
            McpArgumentSchema.validate(JSONObject().put("count", 2.5), schema)
        }
        assertThrows(IllegalArgumentException::class.java) {
            McpArgumentSchema.validate(JSONObject().put("count", 9), schema)
        }
    }

    @Test fun rejectsOversizedArgumentStrings() {
        val schema = JSONObject().put("type", "object").put("properties", JSONObject()
            .put("query", JSONObject().put("type", "string")))
        assertThrows(IllegalArgumentException::class.java) {
            McpArgumentSchema.validate(JSONObject().put("query", "x".repeat(9000)), schema)
        }
    }

    @Test fun nullableUnionAndTypedAdditionalPropertiesAreValidated(){
        val schema=JSONObject("""{"type":"object","required":["title"],"properties":{"title":{"type":["string","null"]},"meta":{"type":"object","additionalProperties":{"type":"integer"}}},"additionalProperties":false}""")
        McpArgumentSchema.validate(JSONObject("""{"title":null,"meta":{"a":1}}"""),schema)
        McpArgumentSchema.validate(JSONObject("""{"title":"fixture","meta":{"a":1}}"""),schema)
        assertThrows(IllegalArgumentException::class.java){McpArgumentSchema.validate(JSONObject("""{"title":3}"""),schema)}
        assertThrows(IllegalArgumentException::class.java){McpArgumentSchema.validate(JSONObject("""{"title":null,"meta":{"a":"1"}}"""),schema)}
    }

    @Test fun enumAndConstDoNotConfuseStringsWithNumbersOrNull(){
        val schema=JSONObject("""{"type":"object","properties":{"x":{"enum":[1,null,{"a":2}]}}}""")
        McpArgumentSchema.validate(JSONObject("""{"x":1}"""),schema)
        McpArgumentSchema.validate(JSONObject("""{"x":null}"""),schema)
        McpArgumentSchema.validate(JSONObject("""{"x":{"a":2}}"""),schema)
        assertThrows(IllegalArgumentException::class.java){McpArgumentSchema.validate(JSONObject("""{"x":"1"}"""),schema)}
        assertThrows(IllegalArgumentException::class.java){McpArgumentSchema.validate(JSONObject("""{"x":"null"}"""),schema)}
    }

    @Test fun compositionsEnforceExactOneAndAll(){
        val schema=JSONObject("""{"type":"object","properties":{"x":{"oneOf":[{"type":"integer"},{"type":"number"}]},"y":{"allOf":[{"type":"number","minimum":2},{"type":"number","exclusiveMaximum":5}]},"z":{"anyOf":[{"type":"string"},{"type":"null"}]}}}""")
        McpArgumentSchema.validate(JSONObject("""{"x":1.5,"y":3,"z":null}"""),schema)
        assertThrows(IllegalArgumentException::class.java){McpArgumentSchema.validate(JSONObject("""{"x":1}"""),schema)}
        assertThrows(IllegalArgumentException::class.java){McpArgumentSchema.validate(JSONObject("""{"y":5}"""),schema)}
        assertThrows(IllegalArgumentException::class.java){McpArgumentSchema.validate(JSONObject("""{"z":false}"""),schema)}
        val unsupported = JSONObject().put("type","object").put("properties",JSONObject().put("x",JSONObject().put("\$ref","https://example.invalid/schema")))
        assertThrows(IllegalArgumentException::class.java){McpArgumentSchema.validateSchema(unsupported)}
    }
}
