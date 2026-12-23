"use strict";
// Source contracts of screens that are divided by responsibility. A contract is about the screen, so it reads every
// file of it, in the order the parts appear to the user.
const fs=require("node:fs"),path=require("node:path");
const app=path.join(__dirname,"../../android-native/app/src");
const cortexRoot="cortex/java/my/aksara/nativeapp/core/linux/",chatRoot="main/java/my/aksara/nativeapp/feature/chat/";
const join=(root,names)=>names.map(name=>fs.readFileSync(path.join(app,root,name+".kt"),"utf8")).join("\n");
const cortexParts=["CortexPreviewViewModel","CortexComposer","CortexPreviewScreen","CortexDashboard","CortexDialogs","CortexStorage","CortexCommandBar",
 "CortexControls","CortexTutorialLibrary","CortexMonitor","CortexInitialization","CortexPackagesPanel","CortexGitHubPanel","CortexDoctorPanel"];
const cameraParts=["CameraVisionState","CameraVisionEffects","CameraVisionDialog","CameraVisionSession","CameraVisionCapture",
 "CameraVisionViewfinder","CameraVisionReview","CameraVisionLiveControls","CameraVisionControls","CameraVisionStorage"];
module.exports={cortexPart:name=>join(cortexRoot,[name]),cortexWorkspace:()=>join(cortexRoot,cortexParts),cameraVision:()=>join(chatRoot,cameraParts)};
