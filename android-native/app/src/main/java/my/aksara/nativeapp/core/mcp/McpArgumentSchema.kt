package my.aksara.nativeapp.core.mcp

import org.json.JSONArray
import org.json.JSONObject

/** Small, fail-closed subset of JSON Schema used to validate MCP tool arguments locally. */
internal object McpArgumentSchema {
    fun validate(arguments: JSONObject, schema: JSONObject) {
        require(arguments.toString().length <= MAX_ARGUMENT_CHARS)
        validateValue(arguments, schema, 0)
    }

    private fun validateValue(value: Any, schema: JSONObject, depth: Int) {
        require(depth <= MAX_DEPTH) { "MCP input schema is nested too deeply." }
        val type = schema.optString("type").ifBlank {
            if (schema.has("properties") || schema.has("required")) "object" else ""
        }

        when (type) {
            "object" -> {
                require(value is JSONObject) { "MCP argument must be an object." }
                val properties = schema.optJSONObject("properties") ?: JSONObject()
                val required = schema.optJSONArray("required") ?: JSONArray()
                require(properties.length() <= MAX_PROPERTIES && required.length() <= MAX_PROPERTIES)
                for (i in 0 until required.length()) {
                    val key = required.optString(i)
                    require(key.isNotBlank() && value.has(key) && value.opt(key) != JSONObject.NULL) {
                        "MCP required argument is missing: $key"
                    }
                }
                val keys = value.keys()
                var count = 0
                while (keys.hasNext()) {
                    val key = keys.next()
                    count++
                    require(count <= MAX_PROPERTIES) { "MCP object has too many properties." }
                    val propertySchema = properties.optJSONObject(key)
                    if (propertySchema == null) {
                        require(schema.optBoolean("additionalProperties", true)) {
                            "MCP argument is not allowed: $key"
                        }
                    } else {
                        validateValue(value.get(key), propertySchema, depth + 1)
                    }
                }
            }
            "array" -> {
                require(value is JSONArray) { "MCP argument must be an array." }
                require(value.length() <= MAX_ARRAY_ITEMS)
                if (schema.has("minItems")) require(value.length() >= schema.optInt("minItems"))
                if (schema.has("maxItems")) require(value.length() <= schema.optInt("maxItems"))
                val itemSchema = schema.optJSONObject("items")
                if (itemSchema != null) {
                    for (i in 0 until value.length()) validateValue(value.get(i), itemSchema, depth + 1)
                }
            }
            "string" -> {
                require(value is String) { "MCP argument must be a string." }
                require(value.length <= MAX_STRING_CHARS)
                if (schema.has("minLength")) require(value.length >= schema.optInt("minLength"))
                if (schema.has("maxLength")) require(value.length <= schema.optInt("maxLength"))
            }
            "integer" -> {
                require(value is Number && value.toDouble().isFinite() &&
                    value.toDouble() % 1.0 == 0.0) { "MCP argument must be an integer." }
                validateNumber(value, schema)
            }
            "number" -> {
                require(value is Number && value.toDouble().isFinite()) { "MCP argument must be a number." }
                validateNumber(value, schema)
            }
            "boolean" -> require(value is Boolean) { "MCP argument must be a boolean." }
            "null" -> require(value == JSONObject.NULL) { "MCP argument must be null." }
            "" -> Unit
            else -> throw IllegalArgumentException("Unsupported MCP schema type: $type")
        }

        val enumValues = schema.optJSONArray("enum")
        if (enumValues != null) {
            require((0 until enumValues.length()).any { enumValues.opt(it).toString() == value.toString() }) {
                "MCP argument is outside its allowed values."
            }
        }
    }

    private fun validateNumber(value: Number, schema: JSONObject) {
        val number = value.toDouble()
        if (schema.has("minimum")) require(number >= schema.optDouble("minimum"))
        if (schema.has("maximum")) require(number <= schema.optDouble("maximum"))
    }

    private const val MAX_DEPTH = 8
    private const val MAX_PROPERTIES = 64
    private const val MAX_ARRAY_ITEMS = 128
    private const val MAX_STRING_CHARS = 8192
    private const val MAX_ARGUMENT_CHARS = 32_000
}
