import usage from "../netlify/functions/aksara-public-usage.mjs";
export default request => usage(request);
// Netlify reads this setting from the text of this file: a config that is imported, or set beside a `handler`, is ignored.
export const config={rateLimit:{windowLimit:30,windowSize:60,aggregateBy:["ip","domain"]}};
