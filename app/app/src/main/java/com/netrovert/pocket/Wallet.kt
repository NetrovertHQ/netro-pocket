package com.netrovert.pocket

import android.net.Uri
import android.util.Base64
import com.solana.mobilewalletadapter.clientlib.ActivityResultSender
import com.solana.mobilewalletadapter.clientlib.ConnectionIdentity
import com.solana.mobilewalletadapter.clientlib.MobileWalletAdapter
import com.solana.mobilewalletadapter.clientlib.Solana
import com.solana.mobilewalletadapter.clientlib.TransactionResult

/** Mobile Wallet Adapter: one wallet hand-off does both connect and sign (works with Seeker's wallet, Phantom, Solflare...). */
class Wallet(private val store: Store) {
    private val mwa = MobileWalletAdapter(
        ConnectionIdentity(Uri.parse("https://netroverthq.com"), Uri.parse("favicon.ico"), "Netro Pocket")
    ).apply { blockchain = Solana.Mainnet; authToken = store.mwaToken }

    sealed class Out {
        class Signed(val wallet: String, val signatureB64: String) : Out()
        class Failed(val message: String) : Out()
    }

    suspend fun connectAndSign(sender: ActivityResultSender, message: String): Out {
        val msg = message.toByteArray(Charsets.UTF_8)
        val res = mwa.transact(sender) { auth ->
            val pk = auth.accounts.firstOrNull()?.publicKey ?: auth.publicKey
            val signed = signMessagesDetached(arrayOf(msg), arrayOf(pk))
            pk to signed.messages.first().signatures.first()
        }
        return when (res) {
            is TransactionResult.Success -> {
                store.mwaToken = mwa.authToken
                val (pk, sig) = res.payload
                Out.Signed(Base58.encode(pk), Base64.encodeToString(sig, Base64.NO_WRAP))
            }
            is TransactionResult.NoWalletFound -> Out.Failed("No Solana wallet found on this phone. Seeker's wallet, Phantom or Solflare all work.")
            is TransactionResult.Failure -> {
                store.mwaToken = null; mwa.authToken = null
                Out.Failed(if (res.message.contains("declin", true) || res.message.contains("cancel", true)) "You cancelled in the wallet. Tap Connect to try again." else "The wallet didn't finish. Tap Connect to try again.")
            }
        }
    }
}

object Base58 {
    private const val A = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz"
    fun encode(input: ByteArray): String {
        var n = java.math.BigInteger(1, input); val sb = StringBuilder(); val b58 = java.math.BigInteger.valueOf(58)
        while (n > java.math.BigInteger.ZERO) { val qr = n.divideAndRemainder(b58); sb.append(A[qr[1].toInt()]); n = qr[0] }
        for (b in input) { if (b.toInt() == 0) sb.append('1') else break }
        return sb.reverse().toString()
    }
}
