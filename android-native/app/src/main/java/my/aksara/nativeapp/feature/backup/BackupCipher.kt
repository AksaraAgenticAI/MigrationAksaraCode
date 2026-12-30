package my.aksara.nativeapp.feature.backup

import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.PushbackInputStream
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.text.Normalizer
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

internal enum class BackupProblem { NOT_A_BACKUP,WRONG_PASSPHRASE,DAMAGED,NEWER_VERSION }
internal class BackupException(val problem:BackupProblem):IOException(problem.name)

/**
 * One file, one passphrase. The key comes from the passphrase and a salt that is new for every backup, so no two files
 * share a key. The content is sealed in pieces of 64 KiB with AES-256-GCM; each piece carries its place and whether it
 * is the last one, so a piece that is changed, moved, missing or added is refused. The header is bound to every piece.
 */
internal class BackupKey private constructor(private val secret:SecretKey,internal val header:ByteArray) {
    /** Only for the device-private restore journal. This material must itself be
     * sealed with the device Keystore key; it is never a portable backup entry. */
    internal fun journalMaterial():ByteArray=header+secret.encoded
    fun seal(target:OutputStream):OutputStream {target.write(header);return Sealed(target)}
    /** [source] must stand at the start of the file; its header has to be the one this key was made from. */
    fun open(source:InputStream):InputStream {
        val found=ByteArray(HEADER)
        try{
            try{DataInputStream(source).readFully(found)}catch(_:EOFException){throw BackupException(BackupProblem.NOT_A_BACKUP)}
            if(!found.contentEquals(header))throw BackupException(BackupProblem.DAMAGED)
            return Opened(PushbackInputStream(source,1))
        }catch(e:Throwable){runCatching{source.close()};throw e}
    }
    private fun cipher(mode:Int,index:Int,last:Boolean)=Cipher.getInstance("AES/GCM/NoPadding").apply{
        init(mode,secret,GCMParameterSpec(128,ByteBuffer.allocate(12).putInt(7,index).put(11,if(last)1 else 0).array()))
        updateAAD(header)
    }

    private inner class Sealed(private val out:OutputStream):OutputStream() {
        private val piece=ByteArray(PIECE);private var size=0;private var index=0;private var closed=false
        private fun flushPiece(last:Boolean){out.write(cipher(Cipher.ENCRYPT_MODE,index,last).doFinal(piece,0,size));index=Math.addExact(index,1);size=0}
        override fun write(value:Int)=write(byteArrayOf(value.toByte()),0,1)
        override fun write(bytes:ByteArray,from:Int,count:Int) {
            var at=from;var left=count
            while(left>0){
                // A full piece waits until more arrives: only then is it known not to be the last one.
                if(size==PIECE)flushPiece(false)
                val part=minOf(left,PIECE-size)
                System.arraycopy(bytes,at,piece,size,part);size+=part;at+=part;left-=part
            }
        }
        override fun close(){
            if(closed)return;closed=true
            try{flushPiece(true);out.flush()}finally{piece.fill(0);out.close()}
        }
    }
    private inner class Opened(private val source:PushbackInputStream):InputStream() {
        private var piece=ByteArray(0);private var at=0;private var index=0;private var ended=false
        private val sealed=ByteArray(PIECE+TAG)
        private fun next():Boolean {
            if(ended)return false
            var size=0
            while(size<sealed.size){val count=source.read(sealed,size,sealed.size-size);if(count<0)break;size+=count}
            val after=if(size==sealed.size)source.read() else -1
            ended=after<0
            if(!ended)source.unread(after)
            // Too short to be a piece at all. Providers disagree on what they throw for it, so none is asked.
            if(size<TAG)throw BackupException(BackupProblem.DAMAGED)
            // The first piece answers the only question a wrong passphrase raises; a later failure is damage.
            piece=try{cipher(Cipher.DECRYPT_MODE,index,ended).doFinal(sealed,0,size)}
                catch(_:GeneralSecurityException){throw BackupException(if(index==0)BackupProblem.WRONG_PASSPHRASE else BackupProblem.DAMAGED)}
            index=Math.addExact(index,1);at=0
            return piece.isNotEmpty()||next()
        }
        override fun read():Int=if(at<piece.size||next())piece[at++].toInt() and 255 else -1
        override fun read(bytes:ByteArray,from:Int,count:Int):Int {
            if(count==0)return 0
            if(at>=piece.size&&!next())return -1
            val part=minOf(count,piece.size-at)
            System.arraycopy(piece,at,bytes,from,part);at+=part
            return part
        }
        override fun close(){piece.fill(0);source.close()}
    }

    companion object {
        internal fun fromJournalMaterial(value:ByteArray):BackupKey {
            require(value.size==HEADER+32)
            val header=value.copyOfRange(0,HEADER)
            require(header.copyOf(MAGIC.size).contentEquals(MAGIC)&&header[8]==VERSION)
            return BackupKey(SecretKeySpec(value.copyOfRange(HEADER,value.size),"AES"),header)
        }
        private val MAGIC="AKSARABK".toByteArray(Charsets.US_ASCII)
        private const val VERSION:Byte=1
        private const val SALT=16
        private const val HEADER=8+1+4+SALT
        private const val PIECE=64*1024
        private const val TAG=16
        internal const val ROUNDS=600_000
        const val MIN_PASSPHRASE=10

        /** Blocking and slow on purpose: it is what makes guessing expensive. */
        /** A staging key has no passphrase or persistent copy and is never reused for another file. */
        fun ephemeral():BackupKey {
            val random=SecureRandom()
            val salt=ByteArray(SALT).also(random::nextBytes)
            val bytes=ByteArray(32).also(random::nextBytes)
            return try{BackupKey(SecretKeySpec(bytes,"AES"),ByteBuffer.allocate(HEADER).put(MAGIC).put(VERSION).putInt(ROUNDS).put(salt).array())}
            finally{bytes.fill(0)}
        }
        fun create(passphrase:String,rounds:Int=ROUNDS):BackupKey {
            require(passphrase.length>=MIN_PASSPHRASE)
            val salt=ByteArray(SALT).also(SecureRandom()::nextBytes)
            return derive(passphrase,ByteBuffer.allocate(HEADER).put(MAGIC).put(VERSION).putInt(rounds).put(salt).array())
        }
        fun of(passphrase:String,source:InputStream):BackupKey {
            val header=ByteArray(HEADER)
            try{DataInputStream(source).readFully(header)}catch(_:EOFException){throw BackupException(BackupProblem.NOT_A_BACKUP)}
            if(!header.copyOf(MAGIC.size).contentEquals(MAGIC))throw BackupException(BackupProblem.NOT_A_BACKUP)
            if(header[8]!=VERSION)throw BackupException(BackupProblem.NEWER_VERSION)
            // The number of rounds is read from the file, so a made-up one must not keep the phone busy for hours.
            if(ByteBuffer.wrap(header).getInt(9) !in 1..5_000_000)throw BackupException(BackupProblem.DAMAGED)
            return derive(passphrase,header)
        }
        private fun derive(passphrase:String,header:ByteArray):BackupKey {
            // The same sentence typed on another keyboard can arrive as other code points.
            val typed=Normalizer.normalize(passphrase,Normalizer.Form.NFC).toCharArray()
            val spec=PBEKeySpec(typed.ifEmpty{charArrayOf(' ')},header.copyOfRange(13,HEADER),ByteBuffer.wrap(header).getInt(9),256)
            try{
                val bytes=SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
                return BackupKey(SecretKeySpec(bytes,"AES"),header).also{bytes.fill(0)}
            }finally{spec.clearPassword();typed.fill(' ')}
        }
        private fun CharArray.ifEmpty(other:()->CharArray)=if(isEmpty())other() else this
    }
}
