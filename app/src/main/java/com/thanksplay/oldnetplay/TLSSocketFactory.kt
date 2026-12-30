package com.thanksplay.oldnetplay

import java.io.IOException
import java.net.InetAddress
import java.net.Socket
import java.security.KeyManagementException
import java.security.NoSuchAlgorithmException
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.X509TrustManager

class TLSSocketFactory(trustManager: X509TrustManager) : SSLSocketFactory() {
    
    private val internalSSLSocketFactory: SSLSocketFactory
    
    init {
        val context: SSLContext = try {
            SSLContext.getInstance("TLSv1.2")
        } catch (e: NoSuchAlgorithmException) {
            SSLContext.getInstance("TLS")
        }
        
        try {
            context.init(null, arrayOf(trustManager), null)
        } catch (e: KeyManagementException) {
            throw RuntimeException("Failed to initialize SSLContext", e)
        }
        
        internalSSLSocketFactory = context.socketFactory
    }
    
    override fun getDefaultCipherSuites(): Array<String> = internalSSLSocketFactory.defaultCipherSuites
    
    override fun getSupportedCipherSuites(): Array<String> = internalSSLSocketFactory.supportedCipherSuites
    
    override fun createSocket(): Socket {
        return enableTLSOnSocket(internalSSLSocketFactory.createSocket())
    }
    
    override fun createSocket(s: Socket, host: String, port: Int, autoClose: Boolean): Socket {
        return enableTLSOnSocket(internalSSLSocketFactory.createSocket(s, host, port, autoClose))
    }
    
    override fun createSocket(host: String, port: Int): Socket {
        return enableTLSOnSocket(internalSSLSocketFactory.createSocket(host, port))
    }
    
    override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int): Socket {
        return enableTLSOnSocket(internalSSLSocketFactory.createSocket(host, port, localHost, localPort))
    }
    
    override fun createSocket(host: InetAddress, port: Int): Socket {
        return enableTLSOnSocket(internalSSLSocketFactory.createSocket(host, port))
    }
    
    override fun createSocket(address: InetAddress, port: Int, localAddress: InetAddress, localPort: Int): Socket {
        return enableTLSOnSocket(internalSSLSocketFactory.createSocket(address, port, localAddress, localPort))
    }
    
    private fun enableTLSOnSocket(socket: Socket): Socket {
        if (socket is SSLSocket) {
            val enabledProtocols = socket.enabledProtocols.toList()
            val supportedProtocols = socket.supportedProtocols.toList()
            
            val protocolsToEnable = mutableListOf<String>()
            
            if (supportedProtocols.contains("TLSv1.2")) {
                protocolsToEnable.add("TLSv1.2")
            }
            if (supportedProtocols.contains("TLSv1.1")) {
                protocolsToEnable.add("TLSv1.1")
            }
            if (enabledProtocols.contains("TLSv1")) {
                protocolsToEnable.add("TLSv1")
            }
            
            if (protocolsToEnable.isNotEmpty()) {
                socket.enabledProtocols = protocolsToEnable.toTypedArray()
            }
        }
        return socket
    }
}
