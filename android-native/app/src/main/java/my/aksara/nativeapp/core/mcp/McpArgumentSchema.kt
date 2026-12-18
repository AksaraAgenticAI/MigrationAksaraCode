package my.aksara.nativeapp.core.mcp

import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal

/**
 * Bounded, fail-closed JSON Schema subset for MCP tool arguments. No external references,
 * arbitrary regular expressions or silently ignored validation keywords.
 */
internal object McpArgumentSchema {
    private val types=setOf("object","array","string","integer","number","boolean","null")
    private val compositions=listOf("anyOf","oneOf","allOf")
    private val bounds=listOf("minLength","maxLength","minItems","maxItems","minProperties","maxProperties")
    private val keywords=setOf(
        "type","properties","required","additionalProperties","items","enum","const",
        "minimum","maximum","exclusiveMinimum","exclusiveMaximum","minLength","maxLength",
        "minItems","maxItems","minProperties","maxProperties","anyOf","oneOf","allOf",
        "description","title","\$schema","default","examples","deprecated","readOnly","writeOnly","\$comment",
        "format","uniqueItems","multipleOf"
    )
    private class Budget {
        private var remaining=MAX_VALIDATION_STEPS
        fun step(){require(--remaining>=0){"MCP schema validation budget exceeded."}}
        fun check(){require(remaining>=0){"MCP schema validation budget exceeded."}}
    }

    fun validateSchema(schema:JSONObject){ normalizedSchema(schema) }

    /** Resolve only local JSON Pointer references in the original document.
     * No network lookup, recursive schema expansion or executable annotations. */
    private fun normalizedSchema(schema:JSONObject):JSONObject{
        require(schema.toString().length<=MAX_SCHEMA_CHARS)
        val budget=Budget()
        fun pointer(ref:String):JSONObject{
            require(ref.startsWith("#/\$defs/")||ref.startsWith("#/definitions/")){"Only local schema definitions are supported."}
            var value:Any=schema
            ref.removePrefix("#/").split('/').forEach{part->
                val key=part.replace("~1","/").replace("~0","~")
                value=(value as? JSONObject)?.get(key)?:error("Invalid schema pointer.")
            }
            return value as? JSONObject?:error("Invalid schema definition.")
        }
        fun expand(node:JSONObject,depth:Int,active:Set<String>):JSONObject{
            budget.step();require(depth<=MAX_DEPTH)
            val ref=node.opt("\$ref")
            if(ref!=null){
                require(ref is String&&ref !in active){"Recursive or invalid schema reference."}
                val target=expand(pointer(ref),depth+1,active+ref)
                val siblings=node.keys().asSequence().filter{it !in setOf("\$ref","\$defs","definitions")}.toList()
                // Annotation siblings do not alter validation. Conjoin validation siblings
                // rather than silently dropping constraints.
                val annotations=setOf("description","title","default","examples","deprecated","readOnly","writeOnly","\$comment","format")
                if(siblings.all{it in annotations}){
                    siblings.forEach{target.put(it,node.get(it))}
                    return target
                }
                val rest=JSONObject()
                siblings.forEach{rest.put(it,node.get(it))}
                return JSONObject().put("allOf",JSONArray().put(target).put(expand(rest,depth+1,active))).apply {
                    // A reference to an object with validation siblings still has an object root.
                    if(declaredTypes(target)==setOf("object")||declaredTypes(rest)==setOf("object"))put("type","object")
                }
            }
            val out=JSONObject()
            node.keys().asSequence().filter{it!="\$defs"&&it!="definitions"}.forEach{key->
                val value=node.get(key)
                when{
                    key=="properties"&&value is JSONObject->{
                        val properties=JSONObject()
                        value.keys().asSequence().forEach{name->properties.put(name,expand(value.getJSONObject(name),depth+1,active))}
                        out.put(key,properties)
                    }
                    key in setOf("items","additionalProperties")&&value is JSONObject->out.put(key,expand(value,depth+1,active))
                    key in compositions&&value is JSONArray->{
                        val items=JSONArray()
                        for(i in 0 until value.length())items.put(expand(value.getJSONObject(i),depth+1,active))
                        out.put(key,items)
                    }
                    else->out.put(key,value)
                }
            }
            return out
        }
        val result=expand(schema,0,emptySet())
        require(result.toString().length<=MAX_SCHEMA_CHARS)
        validateSchemaNode(result,0,Budget())
        require(declaredTypes(result)==setOf("object")){"MCP tool input schema must declare an object at its root."}
        return result
    }

    fun fromFields(schema:JSONObject,fields:Map<String,String>):JSONObject {
        val properties=normalizedSchema(schema).optJSONObject("properties")?:JSONObject()
        val result=JSONObject()
        fields.forEach{(key,value)->
            if(value.isNotBlank()){
                val property=properties.getJSONObject(key)
                val declared=declaredTypes(property)
                val type=if(value=="null"&&"null" in declared&&"string" !in declared)"null"
                    else (declared-"null").singleOrNull()?:declared.singleOrNull()
                val parsed:Any=when(type){
                    "string"->value
                    "integer"->value.toLong()
                    "number"->value.toDouble()
                    "boolean"->value.toBooleanStrict()
                    "object"->JSONObject(value)
                    "array"->JSONArray(value)
                    "null"->{require(value=="null");JSONObject.NULL}
                    else->{
                        val parser=org.json.JSONTokener(value)
                        val decoded=parser.nextValue()
                        require(parser.nextClean()=='\u0000'){"Enter one JSON value."}
                        decoded
                    }
                }
                result.put(key,parsed)
            }
        }
        return result
    }

    fun validate(arguments:JSONObject,schema:JSONObject){
        require(arguments.toString().length<=MAX_ARGUMENT_CHARS)
        val normalized=normalizedSchema(schema)
        validateShape(arguments,0)
        val budget=Budget()
        validateValue(arguments,normalized,0,budget)
        budget.check()
    }

    private fun declaredTypes(schema:JSONObject):Set<String>{
        val value=schema.opt("type")?:return emptySet()
        val list=when(value){
            is String->listOf(value)
            is JSONArray->{
                require(value.length() in 1..types.size)
                (0 until value.length()).map{value.get(it) as? String?:throw IllegalArgumentException("Invalid MCP type.")}
            }
            else->throw IllegalArgumentException("Invalid MCP type.")
        }
        require(list.all{it in types}&&list.distinct().size==list.size){"Unsupported MCP type."}
        return list.toSet()
    }

    private fun validateSchemaNode(schema:JSONObject,depth:Int,budget:Budget){
        budget.step()
        require(depth<=MAX_DEPTH){"MCP input schema is nested too deeply."}
        require(schema.keys().asSequence().all{it in keywords}){"MCP tool schema uses an unsupported constraint."}
        val declared=declaredTypes(schema)
        // Nested schemas may omit type; validate applicable constraints against the instance.
        if(schema.has("properties"))require(schema.opt("properties") is JSONObject)
        if(schema.has("required"))require(schema.opt("required") is JSONArray)
        if(schema.has("items"))require(schema.opt("items") is JSONObject)
        if(schema.has("enum"))require(schema.opt("enum") is JSONArray)
        schema.optJSONObject("properties")?.let{properties->
            require(properties.length()<=MAX_PROPERTIES)
            properties.keys().asSequence().forEach{name->
                require(name.isNotBlank()&&name.length<=128)
                validateSchemaNode(properties.getJSONObject(name),depth+1,budget)
            }
        }
        schema.optJSONArray("required")?.let{required->
            require(required.length()<=MAX_PROPERTIES)
            val names=(0 until required.length()).map{required.get(it) as? String?:throw IllegalArgumentException("Invalid required field.")}
            require(names.all{it.isNotBlank()&&it.length<=128}&&names.distinct().size==names.size)
        }
        if(schema.has("additionalProperties")){
            when(val extra=schema.get("additionalProperties")){
                is Boolean->Unit
                is JSONObject->validateSchemaNode(extra,depth+1,budget)
                else->throw IllegalArgumentException("Unsupported additionalProperties.")
            }
        }
        schema.optJSONObject("items")?.let{validateSchemaNode(it,depth+1,budget)}
        schema.optJSONArray("enum")?.let{values->
            require(values.length() in 1..MAX_ENUM_VALUES)
            for(i in 0 until values.length())validateShape(values.get(i),0)
        }
        if(schema.has("const"))validateShape(schema.get("const"),0)
        if(schema.has("uniqueItems"))require(schema.opt("uniqueItems") is Boolean)
        if(schema.has("multipleOf")){
            val n=schema.get("multipleOf")
            require(n is Number&&n.toDouble().isFinite()&&decimal(n)>BigDecimal.ZERO)
        }
        // JSON Schema format is an annotation in the supported dialect.
        if(schema.has("format"))require(schema.opt("format") is String)
        for(key in compositions)if(schema.has(key)){
            val alternatives=schema.getJSONArray(key)
            require(alternatives.length() in 1..MAX_ALTERNATIVES)
            for(i in 0 until alternatives.length())validateSchemaNode(alternatives.getJSONObject(i),depth+1,budget)
        }
        for(key in listOf("minimum","maximum","exclusiveMinimum","exclusiveMaximum"))if(schema.has(key)){
            val n=schema.get(key)
            require(n is Number&&n.toDouble().isFinite()){"Invalid numeric bound."}
        }
        for(key in bounds)if(schema.has(key)){
            val n=schema.get(key)
            require(n is Number&&n.toDouble().isFinite()&&n.toDouble()==n.toInt().toDouble()&&n.toInt()>=0){"Invalid integer bound."}
        }
        for((min,max) in listOf("minLength" to "maxLength","minItems" to "maxItems","minProperties" to "maxProperties"))
            if(schema.has(min)&&schema.has(max))require(schema.getInt(min)<=schema.getInt(max))
        if(schema.has("minimum")&&schema.has("maximum"))require(decimal(schema.get("minimum") as Number)<=decimal(schema.get("maximum") as Number))
    }

    private fun validateShape(value:Any,depth:Int){
        require(depth<=MAX_DEPTH){"MCP argument nested too deeply."}
        when(value){
            is JSONObject->{require(value.length()<=MAX_PROPERTIES)
                value.keys().asSequence().forEach{key->require(key.isNotBlank()&&key.length<=128);validateShape(value.get(key),depth+1)}}
            is JSONArray->{require(value.length()<=MAX_ARRAY_ITEMS)
                for(i in 0 until value.length())validateShape(value.get(i),depth+1)}
            is String->require(value.length<=MAX_STRING_CHARS)
            is Number->require(value.toDouble().isFinite())
            is Boolean->Unit
            else->require(value===JSONObject.NULL)
        }
    }

    private fun matchesType(value:Any,type:String):Boolean=when(type){
        "object"->value is JSONObject
        "array"->value is JSONArray
        "string"->value is String
        "integer"->value is Number&&decimal(value).stripTrailingZeros().scale()<=0
        "number"->value is Number
        "boolean"->value is Boolean
        "null"->value===JSONObject.NULL
        else->false
    }

    private fun validateValue(value:Any,schema:JSONObject,depth:Int,budget:Budget){
        budget.step()
        require(depth<=MAX_DEPTH)
        val declared=declaredTypes(schema)
        require(declared.isEmpty()||declared.any{matchesType(value,it)}){"MCP argument type mismatch."}
        when(value){
            is JSONObject->{
                val properties=schema.optJSONObject("properties")?:JSONObject()
                val required=schema.optJSONArray("required")?:JSONArray()
                for(i in 0 until required.length())require(value.has(required.getString(i))){"MCP required argument missing."}
                checkSize(value.length(),schema,"minProperties","maxProperties")
                value.keys().asSequence().forEach{key->
                    val property=properties.optJSONObject(key)
                    if(property!=null)validateValue(value.get(key),property,depth+1,budget)
                    else when(val extra=schema.opt("additionalProperties")){
                        is JSONObject->validateValue(value.get(key),extra,depth+1,budget)
                        false->throw IllegalArgumentException("MCP argument is not allowed: "+key)
                        else->Unit
                    }
                }
            }
            is JSONArray->{
                checkSize(value.length(),schema,"minItems","maxItems")
                if(schema.optBoolean("uniqueItems"))for(i in 0 until value.length())for(j in 0 until i){
                    budget.step()
                    require(!equalJson(value.get(i),value.get(j))){"MCP array contains duplicate values."}
                }
                schema.optJSONObject("items")?.let{item->for(i in 0 until value.length())validateValue(value.get(i),item,depth+1,budget)}
            }
            is String->checkSize(value.codePointCount(0,value.length),schema,"minLength","maxLength")
            is Number->{
                val n=decimal(value)
                if(schema.has("multipleOf"))require(n.remainder(decimal(schema.get("multipleOf") as Number)).compareTo(BigDecimal.ZERO)==0)
                if(schema.has("minimum"))require(n>=decimal(schema.get("minimum") as Number))
                if(schema.has("maximum"))require(n<=decimal(schema.get("maximum") as Number))
                if(schema.has("exclusiveMinimum"))require(n>decimal(schema.get("exclusiveMinimum") as Number))
                if(schema.has("exclusiveMaximum"))require(n<decimal(schema.get("exclusiveMaximum") as Number))
            }
        }
        schema.optJSONArray("enum")?.let{values->require((0 until values.length()).any{equalJson(values.get(it),value)}){"MCP argument outside allowed values."}}
        if(schema.has("const"))require(equalJson(schema.get("const"),value)){"MCP constant mismatch."}
        for(key in compositions){
            val alternatives=schema.optJSONArray(key)?:continue
            var matched=0
            for(i in 0 until alternatives.length()){
                try{validateValue(value,alternatives.getJSONObject(i),depth+1,budget);matched++}
                catch(_:IllegalArgumentException){budget.check()}
            }
            require(when(key){"allOf"->matched==alternatives.length();"oneOf"->matched==1;else->matched>0}){"MCP schema alternative mismatch."}
        }
    }

    private fun checkSize(size:Int,schema:JSONObject,min:String,max:String){
        if(schema.has(min))require(size>=schema.getInt(min))
        if(schema.has(max))require(size<=schema.getInt(max))
    }
    private fun decimal(n:Number)=BigDecimal(n.toString())
    private fun equalJson(a:Any,b:Any):Boolean=when{
        a is Number&&b is Number->decimal(a).compareTo(decimal(b))==0
        a is JSONObject&&b is JSONObject->a.length()==b.length()&&a.keys().asSequence().all{b.has(it)&&equalJson(a.get(it),b.get(it))}
        a is JSONArray&&b is JSONArray->a.length()==b.length()&&(0 until a.length()).all{equalJson(a.get(it),b.get(it))}
        a===JSONObject.NULL||b===JSONObject.NULL->a===b
        a is String&&b is String->a==b
        a is Boolean&&b is Boolean->a==b
        else->false
    }
    private const val MAX_DEPTH=8
    private const val MAX_PROPERTIES=64
    private const val MAX_ARRAY_ITEMS=128
    private const val MAX_STRING_CHARS=8192
    private const val MAX_ARGUMENT_CHARS=32000
    private const val MAX_SCHEMA_CHARS=32000
    private const val MAX_ENUM_VALUES=64
    private const val MAX_ALTERNATIVES=8
    private const val MAX_VALIDATION_STEPS=8192
}
