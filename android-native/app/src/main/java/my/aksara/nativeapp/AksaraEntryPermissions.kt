package my.aksara.nativeapp

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

internal object AksaraEntryPermissions {
    data class Requirement(val label:String,val permissions:List<String>,val any:Boolean=false,val optional:Boolean=false){
        fun granted(check:(String)->Boolean)=if(any)permissions.any(check) else permissions.all(check)
    }
    fun requirements(sdk:Int,targetSdk:Int=sdk):List<Requirement> = buildList {
        if(sdk>=33&&targetSdk>=33)add(Requirement("Notifikasi · status tugasan",listOf(Manifest.permission.POST_NOTIFICATIONS)))
        add(Requirement("Lokasi · cuaca dan waktu solat",listOf(Manifest.permission.ACCESS_COARSE_LOCATION,Manifest.permission.ACCESS_FINE_LOCATION),any=true))
        add(Requirement("Kalendar · acara Malaysia",listOf(Manifest.permission.READ_CALENDAR)))
        add(Requirement("Mikrofon · Voice Chat",listOf(Manifest.permission.RECORD_AUDIO)))
        if(sdk>=31&&targetSdk>=31)add(Requirement("Bluetooth · audio Voice Chat",listOf(Manifest.permission.BLUETOOTH_CONNECT)))
        add(Requirement("Kamera · Camera Vision",listOf(Manifest.permission.CAMERA),optional=true))
    }
    fun missing(sdk:Int,targetSdk:Int=sdk,check:(String)->Boolean)=requirements(sdk,targetSdk).filterNot{it.granted(check)}.flatMap{it.permissions}
    fun missing(context:Context)=missing(Build.VERSION.SDK_INT,context.applicationInfo.targetSdkVersion){context.checkSelfPermission(it)==PackageManager.PERMISSION_GRANTED}
    fun missingRequired(sdk:Int,targetSdk:Int=sdk,check:(String)->Boolean)=requirements(sdk,targetSdk).filterNot{it.optional}.filterNot{it.granted(check)}.flatMap{it.permissions}
    fun missingRequired(context:Context)=missingRequired(Build.VERSION.SDK_INT,context.applicationInfo.targetSdkVersion){context.checkSelfPermission(it)==PackageManager.PERMISSION_GRANTED}
    fun deniedGroup(sdk:Int,requested:List<String>,check:(String)->Boolean):Boolean =
        requirements(sdk).any{r->r.permissions.any{it in requested}&&!r.granted(check)}
    fun nextGroup(sdk:Int,attempted:Set<String>,targetSdk:Int=sdk,check:(String)->Boolean):List<String> =
        requirements(sdk,targetSdk).firstOrNull{r->!r.granted(check)&&r.permissions.none{it in attempted}}?.permissions.orEmpty()
    fun nextGroup(context:Context,attempted:Set<String>)=nextGroup(Build.VERSION.SDK_INT,attempted,context.applicationInfo.targetSdkVersion){context.checkSelfPermission(it)==PackageManager.PERMISSION_GRANTED}
    fun missingLabels(context:Context)=requirements(Build.VERSION.SDK_INT,context.applicationInfo.targetSdkVersion).filterNot{it.optional}.filterNot{r->r.granted{context.checkSelfPermission(it)==PackageManager.PERMISSION_GRANTED}}.map{it.label}
}
