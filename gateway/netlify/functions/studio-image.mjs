import * as blobs from '@netlify/blobs';
import Ilmu from './lib/aksara-ilmu.js';
import Auth from './lib/aksara-auth.js';
import Usage from './lib/aksara-public-usage.js';
import core from './lib/studio-image-handler.js';
import quota from './lib/studio-quota.js';
import adapt from './lib/studio-request.js';
Ilmu.ledger.library=()=>blobs;
// Keep SDK import at the ESM entrypoint so Netlify traces and packages its dependencies.
const handler=core.createHandler({count:async event=>Usage.record('pictures',(await Auth.resolve(event)).key),reserve:(event,cost,kind)=>quota.reserve(event,cost,kind,{store:blobs.getStore({name:'studio-antara-quota-v2',consistency:'strong'})})});
export default (request,context)=>adapt(request,context,handler,1250000);
