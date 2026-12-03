package com.shizq.bika.core.domain

import com.shizq.bika.core.data.repository.UpdatePromptRepository
import com.shizq.bika.core.model.AppUpdateRelease
import javax.inject.Inject

class IgnoreUpdateVersionUseCase @Inject constructor(
    private val updatePrompts: UpdatePromptRepository,
) {

    suspend operator fun invoke(release: AppUpdateRelease) {
        updatePrompts.setIgnoredVersionCode(release.versionCode)
    }
}