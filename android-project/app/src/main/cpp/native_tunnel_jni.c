#include <jni.h>
#include <stdint.h>
#include <string.h>
#include <unistd.h>
#include <errno.h>
#include <sys/socket.h>
#include <netinet/in.h>
#include <netinet/tcp.h>
#include <fcntl.h>
#include <android/log.h>

#define LOG_TAG "TurboVpnNative"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

static uint16_t compute_ipv4_checksum(const uint8_t *header, size_t len) {
    uint32_t sum = 0;
    for (size_t i = 0; i + 1 < len; i += 2) {
        if (i == 10) {
            continue;
        }
        uint16_t word = ((uint16_t)header[i] << 8) | header[i + 1];
        sum += word;
    }
    if (len & 1U) {
        sum += ((uint16_t)header[len - 1] << 8);
    }
    while (sum >> 16) {
        sum = (sum & 0xFFFFU) + (sum >> 16);
    }
    return (uint16_t)(~sum);
}

JNIEXPORT jint JNICALL
Java_com_turbovpn_pro_vpn_NativePacketEngine_nativeTuneSocket(
        JNIEnv *env,
        jobject thiz,
        jint fd,
        jint sndBufBytes,
        jint rcvBufBytes) {
    (void)env;
    (void)thiz;
    if (fd < 0) {
        return -EINVAL;
    }

    int flags = fcntl(fd, F_GETFL, 0);
    if (flags >= 0) {
        fcntl(fd, F_SETFL, flags | O_NONBLOCK);
    }

    if (sndBufBytes > 0) {
        if (setsockopt(fd, SOL_SOCKET, SO_SNDBUF, &sndBufBytes, sizeof(sndBufBytes)) != 0) {
            LOGE("Failed SO_SNDBUF: %s", strerror(errno));
        }
    }
    if (rcvBufBytes > 0) {
        if (setsockopt(fd, SOL_SOCKET, SO_RCVBUF, &rcvBufBytes, sizeof(rcvBufBytes)) != 0) {
            LOGE("Failed SO_RCVBUF: %s", strerror(errno));
        }
    }

    int nodelay = 1;
    setsockopt(fd, IPPROTO_TCP, TCP_NODELAY, &nodelay, sizeof(nodelay));

    LOGI("Tuned socket fd=%d snd=%d rcv=%d", fd, sndBufBytes, rcvBufBytes);
    return 0;
}

JNIEXPORT jboolean JNICALL
Java_com_turbovpn_pro_vpn_NativePacketEngine_nativeVerifyIpv4Packet(
        JNIEnv *env,
        jobject thiz,
        jbyteArray packet,
        jint length) {
    (void)thiz;
    if (packet == NULL || length < 20) {
        return JNI_FALSE;
    }

    jbyte *bytes = (*env)->GetByteArrayElements(env, packet, NULL);
    if (bytes == NULL) {
        return JNI_FALSE;
    }

    const uint8_t *pkt = (const uint8_t *)bytes;
    uint8_t version = (pkt[0] >> 4) & 0x0F;
    uint8_t ihl = (pkt[0] & 0x0F) * 4;

    jboolean valid = JNI_FALSE;
    if (version == 4 && ihl >= 20 && ihl <= length) {
        uint16_t packetChecksum = ((uint16_t)pkt[10] << 8) | pkt[11];
        uint16_t calculated = compute_ipv4_checksum(pkt, ihl);
        valid = (packetChecksum == calculated) ? JNI_TRUE : JNI_FALSE;
    }

    (*env)->ReleaseByteArrayElements(env, packet, bytes, JNI_ABORT);
    return valid;
}

JNIEXPORT jint JNICALL
Java_com_turbovpn_pro_vpn_NativePacketEngine_nativeDrainTunBlackhole(
        JNIEnv *env,
        jobject thiz,
        jint tunFd,
        jbyteArray scratchBuffer) {
    (void)thiz;
    if (tunFd < 0 || scratchBuffer == NULL) {
        return -EINVAL;
    }
    jsize cap = (*env)->GetArrayLength(env, scratchBuffer);
    jbyte *buf = (*env)->GetByteArrayElements(env, scratchBuffer, NULL);
    if (buf == NULL) {
        return -ENOMEM;
    }

    ssize_t n = read(tunFd, buf, (size_t)cap);
    int result = (n >= 0) ? (jint)n : -errno;

    (*env)->ReleaseByteArrayElements(env, scratchBuffer, buf, JNI_ABORT);
    return result;
}
