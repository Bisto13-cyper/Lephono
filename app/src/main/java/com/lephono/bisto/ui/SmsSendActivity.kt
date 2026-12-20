package com.lephono.bisto.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.lephono.bisto.R
import com.lephono.bisto.data.Prefs
import com.lephono.bisto.platform.SmsCompose
import com.lephono.bisto.platform.SmsSender

/**
 * The default-SMS contract needs an activity that answers ACTION_SENDTO for sms/smsto.
 * This is also where Lephono composes a message from anywhere in the app.
 */
class SmsSendActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = Prefs(this)
        val address = SmsCompose.parseAddress(intent?.dataString)
        val body = SmsCompose.parseBody(intent)

        setContent {
            LephonoTheme(theme = prefs.load().theme, accentIndex = prefs.load().accent) {
                Surface(color = MaterialTheme.colorScheme.background) {
                    ComposeScreen(
                        initialAddress = address,
                        initialBody = body,
                        onSend = { to, text ->
                            SmsSender.send(this, to, text)
                            finish()
                        },
                        onCancel = { finish() }
                    )
                }
            }
        }
    }
}

@Composable
private fun ComposeScreen(
    initialAddress: String,
    initialBody: String,
    onSend: (String, String) -> Unit,
    onCancel: () -> Unit
) {
    var address by remember { mutableStateOf(initialAddress) }
    var body by remember { mutableStateOf(initialBody) }

    Column(
        Modifier
            .fillMaxSize()
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(stringResource(R.string.new_message), style = MaterialTheme.typography.titleLarge)
        OutlinedTextField(
            value = address,
            onValueChange = { address = it },
            label = { Text(stringResource(R.string.message_to)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = body,
            onValueChange = { body = it },
            label = { Text(stringResource(R.string.message_body_label)) },
            minLines = 4,
            modifier = Modifier.fillMaxWidth()
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(
                onClick = { onSend(address.trim(), body.trim()) },
                enabled = address.isNotBlank() && body.isNotBlank()
            ) { Text(stringResource(R.string.send)) }
            TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) }
        }
        Spacer(Modifier.size(8.dp))
    }
}
