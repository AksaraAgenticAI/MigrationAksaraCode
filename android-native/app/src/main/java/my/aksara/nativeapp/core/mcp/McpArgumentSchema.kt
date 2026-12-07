package my.aksara.nativeapp.core.mcp

import org.json.JSONArray
import org.json.JSONObject

/** Fail-closed JSON Schema subset for MCP tool arguments. Unsupported constraints reject the tool. */
internal object McpArgumentSchema {
    fun validateSchema(schema: JSONObject) {
        validateSchemaNode(schema, 0)
        require(schema.optString("type") == "object") {
            "MCP tool input schema must declare an object at its root."
        }
    }

    fun fromFields(schema: JSONObject, fields: Map<String, String>): JSONObject {
        val properties = schema.optJSONObject("properties") ?: JSONObject()
        val result = JSONObject()
        fields.forEach { (key, value) ->
            if (value.isNotBlank()) {
                val property = properties.getJSONObject(key)
                val parsed: Any = when (property.optString("type")) {
                    "string" -> value
                    "integer" -> value.toLong()
                    "number" -> value.toDouble()
                    "boolean" -> value.toBooleanStrict()
                    "object" -> JSONObject(value)
                    "array" -> JSONArray(value)
                    "null" -> { require(value == "null"); JSONObject.NULL }
                    else -> error("Unsupported MCP argument type.")
                }
                result.put(key, parsed)
            }
        }
        return result
    }

    fun validate(arguments: JSONObject, schema: JSONObject) {
        require(arguments.toString().length <= MAX_ARGUMENT_CHARS)
        validateSchema(schema)
        validateValue(arguments, schema, 0)
    }

    private fun validateSchemaNode(schema: JSONObject, depth: Int) {
        require(depth <= MAX_DEPTH) { "MCP input schema is nested too deeply." }
        val allowed = setOf(
            "type", "properties", "required", "additionalProperties", "items", "enum",
            "minimum", "maximum", "minLength", "maxLength", "minItems", "maxItems",
            "minProperties", "maxProperties", "description", "title", "\$schema",
            "default", "examples", "deprecated", "readOnly", "writeOnly", "\$comment"
        )
        val keys = schema.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            require(key in allowed) { "MCP tool schema uses an unsupported constraint: $key" }
        }
        val type = schema.optString("type")
        require(type in setOf("object", "array", "string", "integer", "number", "boolean", "null")) {
            "MCP tool schema declares an unsupported type."
        }
        if (schema.has("properties")) require(schema.opt("properties") is JSONObject)
        if (schema.has("required")) require(schema.opt("required") is JSONArray)
        if (schema.has("items")) require(schema.opt("items") is JSONObject)
        if (schema.has("enum")) require(schema.opt("enum") is JSONArray)
        schema.optJSONObject("properties")?.let { properties ->
            require(properties.length() <= MAX_PROPERTIES)
            val names = properties.keys()
            while (names.hasNext()) {
                val name = names.next()
                require(name.isNotBlank() && name.length <= 128)
                validateSchemaNode(properties.getJSONObject(name), depth + 1)
            }
        }
        schema.optJSONArray("required")?.let { required ->
            require(required.length() <= MAX_PROPERTIES)
            val names = (0 until required.length()).map { required.getString(it) }
            require(names.all { it.isNotBlank() && it.length <= 128 } && names.distinct().size == names.size)
            if (schema.optBoolean("additionalProperties", true) == false) {
                val properties = schema.optJSONObject("properties") ?: JSONObject()
                require(names.all { properties.has(it) }) { "Required MCP properties must be declared." }
            }
        }
        if (schema.has("additionalProperties")) {
            require(schema.get("additionalProperties") is Boolean) {
                "Schema-valued additionalProperties is not supported."
            }
        }
        schema.optJSONObject("items")?.let { validateSchemaNode(it, depth + 1) }
        schema.optJSONArray("enum")?.let { require(it.length() in 1..MAX_ENUM_VALUES) }
        listOf("minimum", "maximum").forEach { key ->
            if (schema.has(key)) require(schema.get(key) is Number &&
                schema.optDouble(key).isFinite()) { "MCP schema numeric bound is invalid." }
        }
        listOf("minLength", "maxLength", "minItems", "maxItems", "minProperties", "maxProperties")
            .forEach { key -> if (schema.has(key)) require(schema.optInt(key, -1) >= 0) }
        listOf("minLength" to "maxLength", "minItems" to "maxItems", "minProperties" to "maxProperties")
            .forEach { (minimum, maximum) ->
                if (schema.has(minimum) && schema.has(maximum)) {
                    require(schema.optInt(minimum) <= schema.optInt(maximum))
                }
            }
        if (schema.has("minimum") && schema.has("maximum")) {
            require(schema.optDouble("minimum") <= schema.optDouble("maximum"))
        }
    }

    private fun validateValue(value: Any, schema: JSONObject, depth: Int) {
        require(depth <= MAX_DEPTH) { "MCP input schema is nested too deeply." }
        val type = schema.optString("type")
        when (type) {
            "object" -> {
                require(value is JSONObject) { "MCP argument must be an object." }
                val properties = schema.optJSONObject("properties") ?: JSONObject()
                val required = schema.optJSONArray("required") ?: JSONArray()
                require(properties.length() <= MAX_PROPERTIES && required.length() <= MAX_PROPERTIES)
                if (schema.has("minProperties")) require(value.length() >= schema.optInt("minProperties"))
                if (schema.has("maxProperties")) require(value.length() <= schema.optInt("maxProperties"))
                for (i in 0 until required.length()) {
                    val key = required.getString(i)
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
            else -> throw IllegalArgumentException("MCP argument schema type is missing or unsupported.")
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
    private const val MAX_ENUM_VALUES = 64
}
