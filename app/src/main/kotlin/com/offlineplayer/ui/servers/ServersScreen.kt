package com.offlineplayer.ui.servers

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.offlineplayer.core.model.ProtocolType
import com.offlineplayer.core.model.ServerConfig

@Composable
fun ServersScreen(viewModel: ServersViewModel = hiltViewModel()) {
    val servers by viewModel.servers.collectAsState()
    val testMessage by viewModel.testMessage.collectAsState()
    val testingId by viewModel.testingServerId.collectAsState()
    var showDialog by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = Color.Black,
        floatingActionButton = {
            FloatingActionButton(onClick = { showDialog = true }) {
                Icon(Icons.Default.Add, contentDescription = "Add server")
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
        ) {
            Text("Servers", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(4.dp))
            Text(
                "FTP/FTPS, SFTP, WebDAV, and direct Jellyfin REST API (no transcoding).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            testMessage?.let { msg ->
                Spacer(Modifier.height(8.dp))
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(msg, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        TextButton(onClick = { viewModel.clearMessage() }) { Text("OK") }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            if (servers.isEmpty()) {
                Text(
                    "No servers configured yet. Tap + to add FTP, SFTP, WebDAV, or Jellyfin.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(servers, key = { it.id }) { server ->
                        ServerCard(
                            server = server,
                            testing = testingId == server.id,
                            onTest = { viewModel.testConnection(server) },
                            onDelete = { viewModel.deleteServer(server) },
                        )
                    }
                }
            }
        }
    }

    if (showDialog) {
        AddServerDialog(
            onDismiss = { showDialog = false },
            onSave = { form ->
                viewModel.saveServer(form)
                showDialog = false
            },
        )
    }
}

@Composable
private fun ServerCard(
    server: ServerConfig,
    testing: Boolean,
    onTest: () -> Unit,
    onDelete: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(server.name, style = MaterialTheme.typography.titleMedium)
                Text(
                    "${server.protocol.displayName} · ${server.host}:${server.port}${server.basePath}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (testing) {
                CircularProgressIndicator(modifier = Modifier.padding(8.dp))
            } else {
                IconButton(onClick = onTest) {
                    Icon(Icons.Default.NetworkCheck, contentDescription = "Test connection")
                }
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Default.Delete, contentDescription = "Delete server")
            }
        }
    }
}

@Composable
private fun AddServerDialog(
    onDismiss: () -> Unit,
    onSave: (ServerFormState) -> Unit,
) {
    var form by remember { mutableStateOf(ServerFormState()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Server") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(ProtocolType.entries) { proto ->
                        FilterChip(
                            selected = form.protocol == proto,
                            onClick = {
                                form = form.copy(
                                    protocol = proto,
                                    port = proto.defaultPort.toString(),
                                    useTls = proto == ProtocolType.FTPS || proto == ProtocolType.WEBDAV,
                                )
                            },
                            label = { Text(proto.name) },
                        )
                    }
                }
                OutlinedTextField(
                    value = form.name,
                    onValueChange = { form = form.copy(name = it) },
                    label = { Text("Display Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = form.host,
                    onValueChange = { form = form.copy(host = it) },
                    label = { Text("Host / IP") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = form.port,
                        onValueChange = { form = form.copy(port = it) },
                        label = { Text("Port") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = form.basePath,
                        onValueChange = { form = form.copy(basePath = it) },
                        label = { Text("Root Path") },
                        singleLine = true,
                        modifier = Modifier.weight(2f),
                    )
                }
                OutlinedTextField(
                    value = form.username,
                    onValueChange = { form = form.copy(username = it) },
                    label = { Text("Username") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = form.password,
                    onValueChange = { form = form.copy(password = it) },
                    label = { Text("Password") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (form.protocol == ProtocolType.SFTP) {
                    OutlinedTextField(
                        value = form.sshPrivateKey,
                        onValueChange = { form = form.copy(sshPrivateKey = it) },
                        label = { Text("SSH Private Key (optional)") },
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = form.hostKeyFingerprint,
                        onValueChange = { form = form.copy(hostKeyFingerprint = it) },
                        label = { Text("Host Key Fingerprint (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (form.protocol == ProtocolType.JELLYFIN) {
                    OutlinedTextField(
                        value = form.apiToken,
                        onValueChange = { form = form.copy(apiToken = it) },
                        label = { Text("API Token (optional, or use login)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (form.protocol == ProtocolType.WEBDAV || form.protocol == ProtocolType.JELLYFIN) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Use HTTPS / TLS", modifier = Modifier.weight(1f))
                        Switch(
                            checked = form.useTls,
                            onCheckedChange = { form = form.copy(useTls = it) },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(form) },
                enabled = form.host.isNotBlank(),
            ) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
