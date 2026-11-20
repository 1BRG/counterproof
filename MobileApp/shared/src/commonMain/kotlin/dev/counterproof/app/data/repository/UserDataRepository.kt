package dev.counterproof.app.data.repository

import dev.counterproof.app.data.BackgroundExecutor
import dev.counterproof.app.data.source.local.dao.UserDataDao

/** Bulk removal of user data from Room (Settings' "Delete all data"); see [UserDataDao.clearUserData]. */
class UserDataRepository(
    private val userDataDao: UserDataDao,
    private val executor: BackgroundExecutor,
) {
    /** Deletes every user row in one transaction, keeping the bundled corpus. Returns the number of user cases removed. */
    suspend fun clearUserData(): Result<Int> = executor.execute {
        Result.success(userDataDao.clearUserData())
    }
}
