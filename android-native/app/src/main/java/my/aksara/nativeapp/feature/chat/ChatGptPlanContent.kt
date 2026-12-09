package my.aksara.nativeapp.feature.chat

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import my.aksara.nativeapp.core.design.*

/** Admission-gated entry. Identity sign-in alone never authorizes inference. */
@Composable internal fun ChatGptPlanContent(){
    val context=LocalContext.current
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(8.dp)){
        AksaraText("Not connected",size=13f,color=AksaraUnifiedGlass.secondary)
        AksaraButton("Setup requirements",{
            runCatching{context.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://developers.openai.com/siwc/token-sharing-open-source")))}
        },Modifier.fillMaxWidth(),height=40.dp)
    }
}
