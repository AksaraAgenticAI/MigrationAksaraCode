"use strict";
/**
 * The gateway's own sentences follow the language of the app that asked, which it names in Accept-Language.
 * An app from before this header keeps getting Malay, as it did. Nothing a model reads is written with say().
 */
const {AsyncLocalStorage}=require("node:async_hooks");
const context=new AsyncLocalStorage();
const english=headers=>/^en\b/i.test(String(headers?.["accept-language"]??headers?.["Accept-Language"]??headers?.get?.("accept-language")??""));
/** Run a handler so that every say() below it knows the language. */
const inLanguage=(headers,work)=>context.run(english(headers),work);
const follow=handler=>(event,...rest)=>inLanguage(event?.headers,()=>handler(event,...rest));
const say=(en,ms)=>context.getStore()?en:ms;
module.exports={say,follow,inLanguage};
