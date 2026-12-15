package com.example.ui.sheets

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.HudBorderSubtle
import com.example.ui.theme.HudSurfaceDark
import com.example.ui.theme.HudSurfaceElevated
import com.example.ui.theme.TelemetryEmerald
import com.example.ui.theme.TextPrimaryLight
import com.example.ui.theme.TextSecondaryMuted

private val MindSparqDeepNavy = Color(0xFF0F2B46)
private val MindSparqCyan = Color(0xFF12A5C4)
private val MindSparqGold = Color(0xFFF59E0B)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutMindSparqSheet(
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = HudSurfaceDark
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Canonical MindSparQ Identity Header
            Surface(
                color = MindSparqDeepNavy,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.2.dp, MindSparqCyan.copy(alpha = 0.7f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.mindsparq_app_icon),
                        contentDescription = "MindSparQ Education & Technology Icon",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(58.dp)
                            .clip(RoundedCornerShape(14.dp))
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "AeroGrid 3D",
                            style = MaterialTheme.typography.titleLarge,
                            color = Color.White,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "MindSparQ Education & Technology",
                            style = MaterialTheme.typography.titleSmall,
                            color = MindSparqCyan,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Empowering Minds, Sparking Innovation.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MindSparqGold
                        )
                    }
                }
            }

            // Leadership & Official Contact
            Surface(
                color = HudSurfaceElevated,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, HudBorderSubtle),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.mindsparq_logo),
                            contentDescription = "MindSparQ Logo",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(8.dp))
                        )
                        Column {
                            Text(
                                text = "CEO / Founder: Samay Budhathoki Chhetri",
                                style = MaterialTheme.typography.titleSmall,
                                color = TextPrimaryLight,
                                fontWeight = FontWeight.Bold
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.LocationOn,
                                    contentDescription = null,
                                    tint = MindSparqGold,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = "Butwal-11, Rupandehi, Nepal",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondaryMuted
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "Phone: +977 9857058666 / +977 9703606382",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextPrimaryLight
                    )
                    Text(
                        text = "Email: merokhoj@gmail.com",
                        style = MaterialTheme.typography.bodySmall,
                        color = MindSparqCyan
                    )
                    Text(
                        text = "Website: www.mindsparqeducation.com.np",
                        style = MaterialTheme.typography.bodySmall,
                        color = MindSparqCyan
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                runCatching {
                                    context.startActivity(
                                        Intent(Intent.ACTION_DIAL, Uri.parse("tel:+9779857058666"))
                                    )
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Call, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Call")
                        }
                        OutlinedButton(
                            onClick = {
                                runCatching {
                                    context.startActivity(
                                        Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:merokhoj@gmail.com"))
                                    )
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Email, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Email")
                        }
                        Button(
                            onClick = {
                                runCatching {
                                    context.startActivity(
                                        Intent(Intent.ACTION_VIEW, Uri.parse("https://www.mindsparqeducation.com.np"))
                                    )
                                }
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MindSparqCyan,
                                contentColor = Color.White
                            ),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Language, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Web")
                        }
                    }
                }
            }

            // Standard Queries, Custom Software & Support / Donations Messaging
            Surface(
                color = HudSurfaceElevated,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, HudBorderSubtle),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Queries & Technical Support",
                        style = MaterialTheme.typography.titleSmall,
                        color = MindSparqCyan,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "General inquiries, academic institutions, partnerships, and technical support — contact merokhoj@gmail.com or +977 9857058666 / +977 9703606382.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondaryMuted
                    )

                    Text(
                        text = "Custom App & Software Development",
                        style = MaterialTheme.typography.titleSmall,
                        color = MindSparqGold,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Custom web, desktop (Windows/macOS/Linux), mobile, AI workflow, and educational platform development services by MindSparQ Education & Technology (merokhoj@gmail.com / +977 9857058666).",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondaryMuted
                    )

                    Text(
                        text = "Support & Open-Source Spirit",
                        style = MaterialTheme.typography.titleSmall,
                        color = TelemetryEmerald,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "100% free & open-source spirit. Anyone wishing to donate or sponsor educational technology development can reach CEO Samay Budhathoki Chhetri via +977 9857058666 or merokhoj@gmail.com.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondaryMuted
                    )
                }
            }

            // Open-Source Stack Credits
            Surface(
                color = HudSurfaceElevated,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, TelemetryEmerald.copy(alpha = 0.55f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Verified,
                        contentDescription = null,
                        tint = TelemetryEmerald,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "100% Open-Source Stack: MapLibre Native OpenGL · OpenFreeMap & OpenStreetMap (ODbL) · AWS Copernicus/Terrarium DEM · Local PMTiles/MBTiles · Android Native Location.",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondaryMuted
                    )
                }
            }

            Spacer(Modifier.height(6.dp))
        }
    }
}
