import report from "../netlify/functions/aksara-report-issue.js";
import adapt from "../netlify/functions/lib/studio-request.js";
import Ilmu from "../netlify/functions/lib/aksara-ilmu.js";
import * as blobs from "@netlify/blobs";
// The list of ended devices is in Blobs. Netlify packs the library only where an import names it.
Ilmu.ledger.library=()=>blobs;
export default (request,context) => adapt(request,context,report.handler,12000);
// Netlify reads this setting from the text of this file: a config that is imported, or set beside a `handler`, is ignored.
export const config={rateLimit:{windowLimit:3,windowSize:180,aggregateBy:["ip","domain"]}};
