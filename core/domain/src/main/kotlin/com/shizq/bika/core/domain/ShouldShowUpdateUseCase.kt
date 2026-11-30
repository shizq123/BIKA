package com.shizq.bika.core.domain

import com.shizq.bika.core.data.repository.UpdatePromptRepository
import com.shizq.bika.core.model.AppUpdateRelease
import javax.inject.Inject

class ShouldShowUpdateUseCase @Inject constructor(
    private val updatePrompts: UpdatePromptRepository,
) {

    suspend operator fun invoke(
        release: AppUpdateRelease,
        isManualCheck: Boolean,
    ): Boolean {
        if (isManualCheck) {
            return true
        }

        if (release.forceUpdate) {
            return true
        }

        val ignoredVersionCode = updatePrompts.getIgnoredVersionCode()

        if (ignoredVersionCode == release.versionCode) {
            return false
        }

        val lastPromptTime = updatePrompts.getLastPromptTimeMillis()

        if (lastPromptTime != null) {
            val now = System.currentTimeMillis()
            val oneDayMillis = 24 * 60 * 60 * 1000L

            if (now - lastPromptTime < oneDayMillis) {
                return false
            }
        }

        return true
    }
}