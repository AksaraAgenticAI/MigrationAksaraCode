import stream from "../netlify/functions/aksara-native-stream.mjs";
export default (request,context) => stream(request,null,"",null,context);
// Netlify reads this setting from the text of this file: a config that is imported, or set beside a `handler`, is ignored.
export const config={rateLimit:{windowLimit:60,windowSize:60,aggregateBy:["ip","domain"]}};
