package my.aksara.nativeapp.core.linux

import androidx.compose.runtime.Composable
import my.aksara.nativeapp.core.design.AksaraText
import my.aksara.nativeapp.core.design.uiLabel

/** Local owner sees the exact requested value. Clipboard is never preview-read before approval. */
@Composable internal fun CortexNativeApprovalDialog(request:CortexNativeCommandBridge.Pending,onDeny:()->Unit,onApprove:()->Unit){
    CortexModal(uiLabel("Ubuntu Android request","Permintaan Android Ubuntu"),onClose=onDeny){
        AksaraText(when(request.action){
            "clipboard-get"->uiLabel("Read the current Android clipboard into Ubuntu? It may contain private information.","Baca papan klip Android semasa ke Ubuntu? Ia mungkin mengandungi maklumat peribadi.")
            "clipboard-set"->uiLabel("Replace the Android clipboard with this text?","Gantikan papan klip Android dengan teks ini?")
            "open"->uiLabel("Open this address in Android?","Buka alamat ini dalam Android?")
            "share"->uiLabel("Open the Android share sheet with this text?","Buka panel perkongsian Android dengan teks ini?")
            "notify"->uiLabel("Show an Ubuntu notification with this text?","Paparkan notifikasi Ubuntu dengan teks ini?")
            "notification-settings"->uiLabel("Open Android notification settings for Aksara?","Buka tetapan notifikasi Android untuk Aksara?")
            "storage-settings"->uiLabel("Open Aksara's Android all-files access settings? You decide permissions in Android.","Buka tetapan akses semua fail Android untuk Aksara? Kau sendiri menentukan izin dalam Android.")
            else->uiLabel("Review this Ubuntu guest request.","Semak permintaan tetamu Ubuntu ini.")
        },size=13f,line=19f)
        if(request.value.isNotBlank())AksaraText(request.value,size=12f,line=18f)
        CortexModalAction(uiLabel("Allow once","Benarkan sekali"),"check",onApprove)
        CortexModalAction(uiLabel("Cancel","Batal"),"close",onDeny)
    }
}
