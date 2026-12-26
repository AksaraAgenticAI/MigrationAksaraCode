"use strict";
const {handlePinnedMcp}=require("../netlify/functions/aksara-native-chat.js");
module.exports={handler:event=>handlePinnedMcp(event)};
