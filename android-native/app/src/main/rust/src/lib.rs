use jni::JNIEnv;
use jni::objects::{JByteArray, JObject, JString, JValue};
use std::io::Read;
use jni::sys::{jintArray, jlong};
use tokenizers::{Tokenizer, TruncationParams};

const MAX_SEQUENCE_LENGTH: usize = 256;

#[unsafe(no_mangle)]
pub extern "system" fn Java_my_aksara_nativeapp_core_embedding_HfJsonEmbeddingTokenizer_nativeCreateFromFile(
    mut env: JNIEnv<'_>,
    _this: JObject<'_>,
    tokenizer_path: JString<'_>,
    expected_sha256: JString<'_>,
) -> jlong {
    // Keep the existing byte-based serde/tokenizers parser exactly the same.
    // Read the pinned local asset once in Rust, rather than retaining a Java byte[]
    // and a second complete JNI conversion of the same 17 MB tokenizer.
    const MAX_BYTES: u64 = 24 * 1024 * 1024;
    let path: String = match env.get_string(&tokenizer_path) {
        Ok(value) => value.into(),
        Err(_) => return 0,
    };
    let file = match std::fs::File::open(path) {
        Ok(value) => value,
        Err(_) => return 0,
    };
    let len = match file.metadata() {
        Ok(meta) if meta.is_file() && meta.len() > 0 && meta.len() <= MAX_BYTES => meta.len(),
        _ => return 0,
    };
    let mut bytes = Vec::with_capacity(len as usize);
    if file.take(MAX_BYTES + 1).read_to_end(&mut bytes).is_err() || bytes.len() as u64 != len {
        return 0;
    }
    let expected: String = match env.get_string(&expected_sha256) {
        Ok(value) => value.into(),
        Err(_) => return 0,
    };
    // Pin the exact Rust bytes that will be parsed, not merely the path checked earlier.
    // Use the existing platform MessageDigest in bounded chunks; no new crypto dependency
    // and no second tokenizer-sized Java byte array.
    match sha256(&mut env, &bytes) {
        Ok(actual) if actual.eq_ignore_ascii_case(&expected) => (),
        _ => return 0,
    }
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

fn sha256(env: &mut JNIEnv<'_>, bytes: &[u8]) -> jni::errors::Result<String> {
    const CHUNK: usize = 64 * 1024;
    let algorithm = env.new_string("SHA-256")?;
    let digest = env.call_static_method(
        "java/security/MessageDigest", "getInstance",
        "(Ljava/lang/String;)Ljava/security/MessageDigest;",
        &[JValue::Object(algorithm.as_ref())],
    )?.l()?;
    let array = env.new_byte_array(CHUNK as i32)?;
    let mut signed = vec![0i8; CHUNK];
    for chunk in bytes.chunks(CHUNK) {
        for (to, from) in signed.iter_mut().zip(chunk.iter()) { *to = *from as i8; }
        env.set_byte_array_region(&array, 0, &signed[..chunk.len()])?;
        env.call_method(&digest, "update", "([BII)V", &[
            JValue::Object(array.as_ref()), JValue::Int(0), JValue::Int(chunk.len() as i32)
        ])?;
    }
    let output = env.call_method(&digest, "digest", "()[B", &[])?.l()?;
    let hash = env.convert_byte_array(JByteArray::from(output))?;
    Ok(hash.iter().map(|b| format!("{b:02x}")).collect())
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
