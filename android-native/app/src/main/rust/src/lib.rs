use jni::JNIEnv;
use jni::objects::{JByteArray, JObject, JString};
use jni::sys::{jintArray, jlong};
use tokenizers::{Tokenizer, TruncationParams};

const MAX_SEQUENCE_LENGTH: usize = 256;

#[unsafe(no_mangle)]
pub extern "system" fn Java_my_aksara_nativeapp_core_embedding_HfJsonEmbeddingTokenizer_nativeCreate(
    mut env: JNIEnv<'_>,
    _this: JObject<'_>,
    tokenizer_json: JByteArray<'_>,
) -> jlong {
    let bytes = match env.convert_byte_array(&tokenizer_json) {
        Ok(value) if !value.is_empty() && value.len() <= 24 * 1024 * 1024 => value,
        _ => return 0,
    };
    let mut tokenizer = match Tokenizer::from_bytes(&bytes) {
        Ok(value) => value,
        Err(_) => return 0,
    };
    let truncation = TruncationParams {
        max_length: MAX_SEQUENCE_LENGTH,
        ..Default::default()
    };
    if tokenizer.with_truncation(Some(truncation)).is_err() {
        return 0;
    }
    Box::into_raw(Box::new(tokenizer)) as jlong
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_my_aksara_nativeapp_core_embedding_HfJsonEmbeddingTokenizer_nativeEncode(
    mut env: JNIEnv,
    _this: JObject,
    tokenizer_ptr: jlong,
    text: JString<'_>,
) -> jintArray {
    if tokenizer_ptr == 0 {
        return std::ptr::null_mut();
    }
    let tokenizer = unsafe { &mut *(tokenizer_ptr as *mut Tokenizer) };
    let input: String = match env.get_string(&text) {
        Ok(value) => value.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    if input.is_empty() || input.chars().count() > 4_000 {
        return std::ptr::null_mut();
    }
    let encoding = match tokenizer.encode(input, true) {
        Ok(value) => value,
        Err(_) => return std::ptr::null_mut(),
    };
    let ids = encoding.get_ids();
    let type_ids = encoding.get_type_ids();
    let attention_mask = encoding.get_attention_mask();
    if ids.is_empty() || ids.len() > MAX_SEQUENCE_LENGTH ||
        type_ids.len() != ids.len() || attention_mask.len() != ids.len() {
        return std::ptr::null_mut();
    }
    // Packed layout: input_ids[n], token_type_ids[n], attention_mask[n].
    let mut packed = Vec::with_capacity(ids.len() * 3);
    packed.extend(ids.iter().map(|id| *id as i32));
    packed.extend(type_ids.iter().map(|id| *id as i32));
    packed.extend(attention_mask.iter().map(|value| *value as i32));
    let output = match env.new_int_array(packed.len() as i32) {
        Ok(value) => value,
        Err(_) => return std::ptr::null_mut(),
    };
    if env.set_int_array_region(&output, 0, &packed).is_err() {
        return std::ptr::null_mut();
    }
    output.into_raw()
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_my_aksara_nativeapp_core_embedding_HfJsonEmbeddingTokenizer_nativeDestroy(
    _env: JNIEnv<'_>,
    _this: JObject,
    tokenizer_ptr: jlong,
) {
    if tokenizer_ptr != 0 {
        drop(unsafe { Box::from_raw(tokenizer_ptr as *mut Tokenizer) });
    }
}
