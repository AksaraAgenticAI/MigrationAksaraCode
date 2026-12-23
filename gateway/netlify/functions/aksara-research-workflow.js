"use strict";
// What the answer may claim about its evidence, by the kind of evidence actually returned.
function guidance(out){
 if(out?.status==="page-read")return "Gunakan teks halaman sebenar yang diberikan. Jangan dakwa menguji rupa visual, JavaScript atau prestasi laman.";
 if(out?.status==="grounded-search"||out?.status==="provider-search")return "Gunakan hasil carian provider dan sumber yang benar-benar dipulangkan. Bezakan sintesis carian daripada pembacaan halaman penuh.";
 if(out?.status==="encyclopedia")return "Rujukan ensiklopedia bukan laporan berita langsung. Petik URL hanya jika sumber menyokong dakwaan.";
 return "Tiada sumber luaran yang disahkan. Jangan mereka URL atau fakta semasa; nyatakan batas semakan live.";
}
module.exports={guidance};
