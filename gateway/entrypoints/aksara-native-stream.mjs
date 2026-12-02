import stream from "../netlify/functions/aksara-native-stream.mjs";
export {config} from "../netlify/functions/aksara-native-stream.mjs";
export default request => stream(request);
