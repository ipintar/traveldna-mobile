@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
package com.traveldna.app.offline
import androidx.compose.runtime.*
import com.traveldna.app.auth.SessionStorage
import kotlinx.coroutines.*
import platform.Foundation.*
@Composable internal actual fun rememberOfflineVault(scope: String): OfflineVault = remember(scope) {
    val directory=NSHomeDirectory()+"/Library/Application Support/TravelDNA"
    val path=directory+"/offline-"+scope.hashCode().toUInt().toString(16)+".json"
    OfflineVault(object:SessionStorage {
        override suspend fun read():String?=withContext(Dispatchers.IO) { NSString.stringWithContentsOfFile(path,NSUTF8StringEncoding,null) }
        override suspend fun write(value:String)=withContext(Dispatchers.IO) {
            NSFileManager.defaultManager.createDirectoryAtPath(directory,true,mapOf(NSFileProtectionKey to NSFileProtectionComplete),null)
            check((value as NSString).writeToFile(path,true,NSUTF8StringEncoding,null))
            NSFileManager.defaultManager.setAttributes(mapOf(NSFileProtectionKey to NSFileProtectionComplete),path,null)
            NSURL.fileURLWithPath(path).setResourceValue(true,NSURLIsExcludedFromBackupKey,null)
            Unit
        }
        override suspend fun clear()=withContext(Dispatchers.IO) { NSFileManager.defaultManager.removeItemAtPath(path,null); Unit }
    },scope)
}
