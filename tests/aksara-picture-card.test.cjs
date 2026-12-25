"use strict";
const test=require("node:test"),assert=require("node:assert/strict"),fs=require("node:fs"),path=require("node:path");
const app=path.join(__dirname,"../android-native/app/src/main/"),read=file=>fs.readFileSync(app+file,"utf8");
const base="java/my/aksara/nativeapp/feature/";

test("a poem, a quotation and a Typewriter page share one picture card",()=>{
 for(const file of ["library/LibraryContent.kt","chat/QuoteFilsafatLibrary.kt","writing/WritingStudio.kt"])assert.match(read(base+file),/PoemCardDialog\(/,file);
 const picture=read(base+"card/PoemCardPicture.kt"),dialog=read(base+"card/PoemCardDialog.kt");
 // Preview, gallery and share draw with the same function; the gallery writer is the one Studio uses.
 assert.match(dialog,/PoemCardPicture\.draw\(/);
 assert.match(picture,/StudioGateway\.save\(/);
 assert.doesNotMatch(picture+dialog,/OkHttp|HttpURLConnection|MediaStore|https?:/);
 // The author goes on the card with a quotation.
 assert.match(read(base+"chat/QuoteFilsafatLibrary.kt"),/CardContent\(translation,credit=listOf\(author,work\)/);
 assert.match(read("res/xml/autonomous_file_paths.xml"),/<cache-path name="poem_cards" path="poem-cards\/" \/>/);
});
