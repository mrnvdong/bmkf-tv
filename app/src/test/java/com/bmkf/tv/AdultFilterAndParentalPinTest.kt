package com.bmkf.tv

import com.bmkf.tv.data.model.AppSettings
import com.bmkf.tv.data.model.MovieItem
import com.bmkf.tv.data.model.SourceId
import com.bmkf.tv.data.security.ParentalLockoutTracker
import com.bmkf.tv.data.security.ParentalPinManager
import com.bmkf.tv.data.security.PinVerifyResult
import com.bmkf.tv.data.source.AdultContentFilter
import com.bmkf.tv.data.storage.LocalStorage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AdultFilterAndParentalPinTest {

    @Test
    fun `bundled adult seed loads synchronously at startup and blocks disguised cross-provider titles`() {
        AdultContentFilter.clearLearnedSlugsForTest()
        assertTrue(
            "Bundled adult_slugs_seed.txt must preload >900 entries at t=0ms",
            AdultContentFilter.seededSlugCount() >= 900
        )

        val disguisedAdultMovies = listOf(
            // Real disguised NguonC / KKPhim `phim-18` items mirrored onto VSMov, CoBePhim, KhoPhim, ShowBox
            MovieItem(SourceId.VSMOV, "ran-va-khuyen-luoi-2008", "Rắn Và Khuyên Lưỡi", originTitle = "Snakes and Earrings"),
            MovieItem(SourceId.COBEPHIM, "hop-dong-bao-nuoi", "Hợp Đồng Bao Nuôi"),
            MovieItem(SourceId.KHOPHIM, "dong-song-trang-2025", "Dòng Sông Trắng (Dục Vọng Bên Sông Trắng)"),
            MovieItem(SourceId.COBEPHIM, "phan-kim-lien-di-ban", "Phan Kim Liên Dị Bản"),
            MovieItem(SourceId.VSMOV, "vu-cong-xinh-dep", "Vũ Công Xinh Đẹp"), // leading hyphen stripped
            MovieItem(SourceId.SHOWBOX, "tt0378417", "A Good Lawyer's Wife", year = "2003"),
            MovieItem(SourceId.SHOWBOX, "tt1362058", "3-D Sex and Zen: Extreme Ecstasy", year = "2011"),
            MovieItem(SourceId.K20, "jnke-043-co-hang-xom", "Cô Hàng Xóm JNKE-043"),
            MovieItem(SourceId.VSMOV, "chuyen-tinh-ban-tinh", "Chuyện Của Bạn Tình", description = "Mối quan hệ bạn tình bí mật")
        )

        disguisedAdultMovies.forEach { adult ->
            assertTrue("Expected adult block on: ${adult.title} (${adult.id})", AdultContentFilter.isAdultMovie(adult))
        }
    }

    @Test
    fun `accented disambiguation prevents false positives on mainstream family dramas and action movies`() {
        val safeMainstreamMovies = listOf(
            MovieItem(SourceId.KKPHIM, "ban-tinh-ca-mua-dong", "Bản Tình Ca Mùa Đông", originTitle = "Winter Sonata"),
            MovieItem(SourceId.COBEPHIM, "hoan-lac-tung", "Hoan Lạc Tụng", originTitle = "Ode to Joy"),
            MovieItem(SourceId.VSMOV, "su-that-tran-trui-ve-pho-wall", "Sự Thật Trần Trụi Về Phố Wall", originTitle = "Wall Street Truth"),
            MovieItem(SourceId.KHOPHIM, "ban-than", "Bạn Thân", year = "2019"), // Must NOT collide with `ban-than-2022`!
            MovieItem(SourceId.K20, "ngan-dam-tinh-yeu", "Ngàn Dặm Tình Yêu"),
            MovieItem(SourceId.SHOWBOX, "tt4154796", "Avengers: Endgame", year = "2019"),
            MovieItem(SourceId.KKPHIM, "ultraman-tiga", "Siêu Nhân Điện Quang Tiga")
        )

        safeMainstreamMovies.forEach { safe ->
            assertFalse("Must NOT false-positive block safe movie: ${safe.title}", AdultContentFilter.isAdultMovie(safe))
        }
    }

    @Test
    fun `parental pin manager hashes with salt, validates 4 digits, and locks out after 5 wrong attempts`() {
        assertFalse(ParentalPinManager.isValidPinFormat(""))
        assertFalse(ParentalPinManager.isValidPinFormat("123"))
        assertFalse(ParentalPinManager.isValidPinFormat("12345"))
        assertFalse(ParentalPinManager.isValidPinFormat("12a4"))
        assertTrue(ParentalPinManager.isValidPinFormat("2580"))

        val hash = ParentalPinManager.hashPin("2580")
        assertEquals(64, hash.length)
        assertNotEquals("2580", hash)
        assertTrue(ParentalPinManager.verifyPin("2580", hash))
        assertFalse(ParentalPinManager.verifyPin("0000", hash))

        var fakeNow = 1_000_000L
        val tracker = ParentalLockoutTracker(clockMs = { fakeNow })

        for (attempt in 1..4) {
            val res = tracker.attemptVerify("0000", hash, fakeNow)
            assertTrue(res is PinVerifyResult.WrongPin)
            assertEquals(5 - attempt, (res as PinVerifyResult.WrongPin).remainingAttempts)
        }

        // 5th wrong attempt triggers 30-second brute-force lockout
        val fifth = tracker.attemptVerify("1111", hash, fakeNow)
        assertTrue(fifth is PinVerifyResult.LockedOut)
        assertEquals(30, (fifth as PinVerifyResult.LockedOut).remainingSeconds)

        // Even the RIGHT PIN is rejected while locked out
        fakeNow += 10_000L
        val duringLock = tracker.attemptVerify("2580", hash, fakeNow)
        assertTrue(duringLock is PinVerifyResult.LockedOut)
        assertEquals(20, (duringLock as PinVerifyResult.LockedOut).remainingSeconds)

        // After 30s expires, valid PIN succeeds cleanly
        fakeNow += 20_500L
        assertEquals(PinVerifyResult.Success, tracker.attemptVerify("2580", hash, fakeNow))
    }

    @Test
    fun `cold boot auto-relocks 18+ and factory reset preserves parental pin against child bypass`() {
        val pinHash = ParentalPinManager.hashPin("1988")
        val unlockedNightSession = AppSettings(
            hideAdultContent = false,
            parentalPinHash = pinHash,
            subtitleTextScale = 1.5f
        )

        // 1. Cold boot MUST re-enable hideAdultContent = true automatically
        val afterColdBoot = LocalStorage.enforceColdBootFamilyLock(unlockedNightSession)
        assertTrue(afterColdBoot.hideAdultContent)
        assertEquals(pinHash, afterColdBoot.parentalPinHash)

        // 2. "Khôi phục cấu hình gốc" MUST preserve parentalPinHash & force hideAdultContent = true
        val afterReset = LocalStorage.buildSafeResetSettings(unlockedNightSession)
        assertTrue(afterReset.hideAdultContent)
        assertEquals(pinHash, afterReset.parentalPinHash)
        assertEquals(1.0f, afterReset.subtitleTextScale, 0.001f)
    }
}
