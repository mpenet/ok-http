(ns s-exp.ok-http.options
  (:require [clojure.java.io :as io]
            [less.awful.ssl :as ssl])
  (:import (java.net InetSocketAddress
                     Proxy
                     Proxy$Type
                     ProxySelector)
           (java.security KeyStore)
           (java.time Duration)
           (java.util.concurrent TimeUnit)
           (javax.net.ssl HostnameVerifier
                          SSLContext
                          TrustManagerFactory
                          X509TrustManager)
           (okhttp3 OkHttpClient$Builder
                    Cache
                    Dispatcher
                    ConnectionPool
                    EventListener
                    EventListener$Factory
                    Authenticator
                    Protocol)))

(defmulti set-option! (fn [^OkHttpClient$Builder _b k _v] k))

(defmethod set-option! :connection-pool
  [^OkHttpClient$Builder b _ connection-pool]
  (.connectionPool b (cond
                       (instance? ConnectionPool connection-pool)
                       connection-pool
                       (map? connection-pool)
                       (let [{:keys [max-idle-connections
                                     keepalive-duration]}
                             connection-pool]
                         (ConnectionPool. (int max-idle-connections)
                                          (long keepalive-duration)
                                          TimeUnit/MILLISECONDS)))))

(defmethod set-option! :ssl-socket-factory
  [^OkHttpClient$Builder b _ [ssl-socket-factory trust-manager]]
  (.sslSocketFactory b ssl-socket-factory trust-manager))

(defn- default-trust-manager []
  (let [tmf (TrustManagerFactory/getInstance (TrustManagerFactory/getDefaultAlgorithm))
        ^KeyStore ks nil
        _ (.init tmf ks)]
    (some (fn [tm] (when (instance? X509TrustManager tm) tm))
          (.getTrustManagers tmf))))

(defmethod set-option! :ssl-context
  [^OkHttpClient$Builder b _ ssl-context]
  (let [[^SSLContext ctx ^X509TrustManager tm] (if (instance? SSLContext ssl-context)
                                                 [ssl-context (default-trust-manager)]
                                                 ssl-context)]
    (.sslSocketFactory b (.getSocketFactory ctx) tm)))

(defmethod set-option! :tls
  [^OkHttpClient$Builder b _ {:as _ssl-config
                              :keys [key cert ca]}]
  (let [sf (.getSocketFactory
            (cond
              (and ca key cert) (ssl/ssl-context key cert ca)
              ca (ssl/ssl-context ca)
              :else (ssl/ssl-context key cert)))
        tm (if ca
             (ssl/trust-manager (ssl/trust-store ca))
             (default-trust-manager))]
    (.sslSocketFactory b sf tm)))

(defmethod set-option! :add-interceptors
  [^OkHttpClient$Builder b _ interceptors]
  (doseq [ix interceptors]
    (set-option! b :add-interceptor ix))
  b)

(defmethod set-option! :add-interceptor
  [^OkHttpClient$Builder b _ interceptor]
  (.addInterceptor b interceptor))

(defmethod set-option! :add-network-interceptors
  [^OkHttpClient$Builder b _ interceptors]
  (doseq [ix interceptors]
    (set-option! b :add-network-interceptor ix))
  b)

(defmethod set-option! :add-network-interceptor
  [^OkHttpClient$Builder b _ interceptor]
  (.addNetworkInterceptor b interceptor))

(defmethod set-option! :follow-redirects
  [^OkHttpClient$Builder b _ v]
  (.followRedirects b v))

(defmethod set-option! :follow-ssl-redirects
  [^OkHttpClient$Builder b _ v]
  (.followSslRedirects b v))

(defmethod set-option! :retry-on-connection-failure
  [^OkHttpClient$Builder b _ v]
  (.retryOnConnectionFailure b v))

(defmethod set-option! :event-listener
  [^OkHttpClient$Builder b _ ^EventListener v]
  (.eventListener b v))

(defmethod set-option! :event-listener-factory
  [^OkHttpClient$Builder b _ ^EventListener$Factory v]
  (.eventListenerFactory b v))

(defmethod set-option! :hostname-verifier
  [^OkHttpClient$Builder b _ ^HostnameVerifier v]
  (.hostnameVerifier b v))

(defmethod set-option! :dispatcher
  [^OkHttpClient$Builder b _ dispatcher]
  (.dispatcher b
               (cond
                 (instance? Dispatcher dispatcher)
                 dispatcher
                 (map? dispatcher)
                 (let [{:as _dispatcher
                        :keys [executor
                               max-requests
                               max-requests-per-host]} dispatcher
                       d ^Dispatcher (Dispatcher. executor)]
                   (when max-requests
                     (.setMaxRequests d (int max-requests)))
                   (when max-requests-per-host
                     (.setMaxRequestsPerHost d (int max-requests-per-host)))
                   d))))

(defmethod set-option! :protocols
  [^OkHttpClient$Builder b _ v]
  (.protocols b (map #(Protocol/get %) v)))

(defmethod set-option! :proxy
  [^OkHttpClient$Builder b _ proxy]
  (.proxy b (if (instance? Proxy proxy)
              proxy
              (let [{:keys [host port type]
                     :or {type :http}} proxy]
                (Proxy. (case type
                          :http Proxy$Type/HTTP
                          :socks Proxy$Type/SOCKS)
                        (InetSocketAddress/createUnresolved ^String host (int port)))))))

(defmethod set-option! :proxy-selector
  [^OkHttpClient$Builder b _ ^ProxySelector v]
  (.proxySelector b v))

(defmethod set-option! :proxy-authenticator
  [^OkHttpClient$Builder b _ ^Authenticator v]
  (.proxyAuthenticator b v))

(defmethod set-option! :authenticator
  [^OkHttpClient$Builder b _ ^Authenticator v]
  (.authenticator b v))

(defmethod set-option! :cache
  [^OkHttpClient$Builder b _ cache]
  (.cache b (if (map? cache)
              (let [{:keys [directory max-size]} cache]
                (when-not (and directory max-size)
                  (throw (ex-info "Invalid cache options, :directory and :max-size are required"
                                  {:type :exoscale.ex/incorrect
                                   :cache cache})))
                (Cache. (io/file directory) (long max-size)))
              ^Cache cache)))

(defmethod set-option! :write-timeout
  [^OkHttpClient$Builder b _ v]
  (.writeTimeout b (Duration/ofMillis v)))

(defmethod set-option! :read-timeout
  [^OkHttpClient$Builder b _ v]
  (.readTimeout b (Duration/ofMillis v)))

(defmethod set-option! :connect-timeout
  [^OkHttpClient$Builder b _ v]
  (.connectTimeout b (Duration/ofMillis v)))

(defmethod set-option! :call-timeout
  [^OkHttpClient$Builder b _ v]
  (.callTimeout b (Duration/ofMillis v)))

(defmethod set-option! :brotli
  [^OkHttpClient$Builder b _ enabled]
  (when enabled
    (throw (UnsupportedOperationException. "Brotli is no longer enabled, until org.brotli:dec gets fixed - see https://nvd.nist.gov/vuln/detail/cve-2026-111497")))
  b)

(defmethod set-option! :default
  [^OkHttpClient$Builder b _k _v]
  b)

(defn set-options!
  ^OkHttpClient$Builder
  [^OkHttpClient$Builder builder opts]
  (reduce
   (fn [builder [k v]]
     (set-option! builder k v))
   builder
   opts))
