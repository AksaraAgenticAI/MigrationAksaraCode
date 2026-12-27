"use strict";
// Where a web search looks and how its findings are told, the same for ILMU's own search and for Aksara's. Malay search words
// mostly find Indonesian pages, whose words, prices and view then end up in an answer for a Malaysian (seen 2026-12-27).
/** For whoever writes the search words. */
const QUERY="Malay search words mostly return Indonesian pages. For world, science or technology topics write the search in English; for a matter that depends on the country, add Malaysia. Follow the user when they name another country, language or publication.";
/** For whoever picks the pages. */
const SOURCES="Prefer the original source of a claim, then established Malaysian and international publications. Use Indonesian pages when the question concerns Indonesia or nothing better was found.";
/** For whoever writes the answer. */
const TELLING="Tell the findings in the user's own language. In Malay, use Malaysian words, never the wording of an Indonesian page, and keep every amount with its real currency. Give dates where they are known, and attribute a surprising or disputed claim to its source instead of stating it as fact.";
module.exports={QUERY,SOURCES,TELLING};
