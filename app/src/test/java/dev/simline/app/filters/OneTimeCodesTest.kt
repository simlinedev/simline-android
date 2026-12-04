package dev.simline.app.filters

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Don't forward one-time codes", English and French. */
class OneTimeCodesTest {

    private fun otp(text: String) = assertTrue("should be a one-time code: $text", OneTimeCodes.looksLikeOneTimeCode(text))
    private fun notOtp(text: String) = assertFalse("should be forwarded: $text", OneTimeCodes.looksLikeOneTimeCode(text))

    @Test fun `English verification and sign-in codes`() {
        otp("Your verification code is 482913")
        otp("482913 is your Acme code. Don't share it with anyone.")
        otp("G-482913 is your Google verification code.")
        otp("Your OTP: 4829")
        otp("Use 123-456 to sign in to Shopify")
        otp("Your one-time passcode is 771234")
        otp("PIN: 9921. Never share this PIN.")
        otp("Your login code: A7K2P9")
        otp("Security code 829 113 for your account")
    }

    @Test fun `French verification and sign-in codes`() {
        otp("Votre code de vérification est 482913")
        otp("482913 est votre code Acme. Ne le partagez avec personne.")
        otp("Code de connexion : 5521")
        otp("Votre mot de passe à usage unique : 739 204")
        otp("Utilisez le code 6612 pour confirmer votre identification")
        otp("VOTRE CODE DE SECURITE EST 118822")
    }

    @Test fun `ordinary texts are forwarded`() {
        notOtp("Can I change the delivery address?")
        notOtp("Your order 48291 has shipped")
        notOtp("Use code SAVE20 for 20% off this weekend")
        notOtp("Votre colis 1Z999 arrive demain")
        notOtp("Meeting at 10:30, room 4")
        notOtp("Votre facture de 1250 € est disponible, code client inclus")
        notOtp("Call me on +44 7700 900123 about the code review")
        notOtp("Offre valable jusqu'au 31/12/2026, code promo inside")
        notOtp("")
    }

    @Test fun `a code needs a keyword, and a keyword needs a code`() {
        notOtp("482913")
        notOtp("Your verification is complete")
        notOtp("Votre code est prêt")
    }
}
