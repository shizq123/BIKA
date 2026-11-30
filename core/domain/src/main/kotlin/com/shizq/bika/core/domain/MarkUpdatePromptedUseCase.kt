package com.shizq.bika.core.domain

import com.shizq.bika.core.data.repository.UpdatePromptRepository
import javax.inject.Inject

class MarkUpdatePromptedUseCase @Inject constructor(
    private val updatePrompts: UpdatePromptRepository,
) {

    suspend operator fun invoke() {
        updatePrompts.setLastPromptTimeMillis(
            timeMillis = System.currentTimeMillis(),
        )
    }
}