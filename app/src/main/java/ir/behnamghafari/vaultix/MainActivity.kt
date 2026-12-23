package ir.behnamghafari.vaultix

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val VaultNavy = Color(0xFF071426)
private val VaultPanel = Color(0xFF10243D)
private val VaultBlue = Color(0xFF19B7FF)
private val VaultSilver = Color(0xFFD8E2EF)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = VaultBlue,
                    background = VaultNavy,
                    surface = VaultPanel,
                    onPrimary = VaultNavy,
                    onBackground = Color.White,
                    onSurface = Color.White
                )
            ) {
                VaultixHome()
            }
        }
    }
}

@Composable
private fun VaultixHome() {
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = VaultNavy
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(VaultNavy)
                .padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(36.dp))
            Box(
                modifier = Modifier
                    .size(104.dp)
                    .background(VaultPanel, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Text("⬡", color = VaultBlue, fontSize = 66.sp, fontWeight = FontWeight.Light)
                Text("✓", color = VaultSilver, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(22.dp))
            Text(
                text = "Vaultix",
                color = VaultSilver,
                fontSize = 34.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.5.sp
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Your Files. Your Privacy.",
                color = VaultBlue,
                fontSize = 14.sp,
                letterSpacing = 1.sp
            )
            Spacer(Modifier.height(52.dp))
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = VaultPanel,
                shape = RoundedCornerShape(24.dp)
            ) {
                Column(
                    modifier = Modifier.padding(22.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Your private space",
                        color = Color.White,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "The secure file engine is being prepared. Your original files will never be removed before the encrypted copy is fully verified.",
                        color = VaultSilver.copy(alpha = 0.78f),
                        fontSize = 14.sp,
                        lineHeight = 21.sp
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            Modifier
                                .size(8.dp)
                                .background(VaultBlue, CircleShape)
                        )
                        Text(
                            text = "Offline mode · No account · No cloud",
                            color = VaultBlue,
                            fontSize = 12.sp
                        )
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            Text(
                text = "SECURITY FIRST  •  BUILT FOR ANDROID",
                modifier = Modifier.fillMaxWidth(),
                color = VaultSilver.copy(alpha = 0.48f),
                fontSize = 10.sp,
                letterSpacing = 1.2.sp,
                textAlign = TextAlign.Center
            )
        }
    }
}
