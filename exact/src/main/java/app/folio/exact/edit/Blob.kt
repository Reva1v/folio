package app.folio.exact.edit

import android.os.Parcel
import android.os.Parcelable
import android.os.SharedMemory

/** Bytes for a binder call. Large ones travel in shared memory: a one-way call has room for about 500 KB in all. */
class Blob(val bytes: ByteArray) : Parcelable {

    override fun describeContents(): Int = if (bytes.size > INLINE) Parcelable.CONTENTS_FILE_DESCRIPTOR else 0

    override fun writeToParcel(target: Parcel, flags: Int) {
        target.writeInt(bytes.size)
        if (bytes.size <= INLINE) {
            target.writeByteArray(bytes)
            return
        }
        SharedMemory.create("folio-blob", bytes.size).use { memory ->
            val buffer = memory.mapReadWrite()
            buffer.put(bytes)
            SharedMemory.unmap(buffer)
            // The parcel keeps a descriptor of its own.
            memory.writeToParcel(target, 0)
        }
    }

    companion object {
        private const val INLINE = 32 * 1024

        @JvmField
        val CREATOR = object : Parcelable.Creator<Blob> {
            override fun createFromParcel(source: Parcel): Blob {
                val size = source.readInt()
                if (size <= INLINE) return Blob(source.createByteArray() ?: ByteArray(0))
                return SharedMemory.CREATOR.createFromParcel(source).use { memory ->
                    val buffer = memory.mapReadOnly()
                    val bytes = ByteArray(size).also(buffer::get)
                    SharedMemory.unmap(buffer)
                    Blob(bytes)
                }
            }

            override fun newArray(size: Int): Array<Blob?> = arrayOfNulls(size)
        }
    }
}
