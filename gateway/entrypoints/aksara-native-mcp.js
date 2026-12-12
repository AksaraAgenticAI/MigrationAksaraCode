"use strict";
const {handlePinnedMcp}=require("../netlify/functions/aksara-native-chat.js");
module.exports={handler:event=>handlePinnedMcp(event),config:{path:"/.netlify/functions/aksara-native-mcp",rateLimit:{windowLimit:30,windowSize:60,aggregateBy:["ip","domain"]}}};
