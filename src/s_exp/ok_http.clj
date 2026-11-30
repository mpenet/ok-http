(ns s-exp.ok-http
  (:require [clojure.string :as str]
            [s-exp.ok-http.options :as options]
            [s-exp.ok-http.request :as request]
            [s-exp.ok-http.response :as response])
  (:refer-clojure :exclude [get])
  (:import
   (java.io InputStream)
   (java.util.concurrent TimeUnit)
   (okhttp3 OkHttpClient
            OkHttpClient$Builder)))

(set! *warn-on-reflection* true)

(def client-options {})

(defn client
  "Creates new `client` from `opts` or creates a new `client` from a `client`,
  copying it's settings and extra `opts`. Returned client can be used with
  `request`.

  Options:

  * `:call-timeout` (in ms)
  * `:read-timeout` (in ms)
  * `:write-timeout` (in ms)
  * `:connect-timeout` (in ms)
  * `:protocols` - sequence of \"http/1.1\", \"h2\", \"h2_prior_knowledge\". Must
    contain \"http/1.1\" (e.g. `[\"h2\" \"http/1.1\"]`), unless it is exactly
    `[\"h2_prior_knowledge\"]` for cleartext HTTP/2
  * `:dispatcher` : map of `:executor`, `:max-requests`, `:max-requests-per-host`
  * `:connection-pool` : map of `:max-idle-connections`, `:keepalive-duration` (in ms)
  * `:retry-on-connection-failure`
  * `:follow-redirects`
  * `:ssl-socket-factory` - tuple of `[ssl-socket-factory trust-manager]`
  * `:ssl-context` - `javax.net.ssl.SSLContext`, or tuple of
    `[ssl-context trust-manager]` when the context uses custom trust managers
  * `:tls` - map of `:ca`, `:cert`, `:key`: `:ca` alone to trust a custom CA,
    `:cert` + `:key` for client certificates (with optional `:ca`)
  * `:follow-ssl-redirects`
  * `:proxy` - `java.net.Proxy` or map of `:host`, `:port`, `:type` (`:http`
    default, or `:socks`)
  * `:proxy-selector` - `java.net.ProxySelector`
  * `:proxy-authenticator` - `okhttp3.Authenticator`
  * `:hostname-verifier`
  * `:authenticator`
  * `:cache` - `okhttp3.Cache`, or map of `:directory` (path or file) and
    `:max-size` (in bytes) for an HTTP cache on disk
  * `:event-listener`
  * `:event-listener-factory`
  * `:add-network-interceptors`
  * `:add-interceptors`"
  ([^OkHttpClient client opts]
   (let [b ^OkHttpClient$Builder (.newBuilder client)]
     (-> b
         (options/set-options! opts)
         (.build))))
  ([opts]
   (let [^OkHttpClient$Builder b
         (-> (OkHttpClient$Builder/new)
             (options/set-options! (into client-options opts)))]
     (.build b)))
  ([]
   (client {})))

(defonce default-client (delay (client {})))

(def request-options
  {:throw-on-error true
   :max-error-body-size (* 1024 1024)
   :response-body-decoder :string})

(defn request
  "Performs an HTTP request using the provided OkHttp client and a request map.
  Returns a Ring-style response map containing keys such as :status, :headers, :body.

  Arguments:
  * `client` (okhttp3.OkHttpClient): Optional, if not provided the default client is used.
  * `request-map` (map): Map describing request parameters.

  Supported keys in `request-map`:
  * `:method` - HTTP method keyword (:get, :post, etc), defaults to :get
  * `:url` - Absolute URL string (required)
  * `:headers` - Map of header names to values
  * `:body` - Request body (string, bytes, stream, file, etc.). InputStream
    bodies (including `:multipart` contents) are always closed by the time
    `request` returns or throws
  * `:query-params` - Map of query parameters to add to URL
  * `:form-params` - Map of form fields, sent as
    `application/x-www-form-urlencoded`. Sequential values add repeated fields
  * `:multipart` - Sequence of parts sent as `multipart/form-data`, each a map
    of `:name`, `:content` (anything accepted by `:body`) and optional
    `:filename`, `:content-type`
  `:body` takes precedence over `:multipart`, which takes precedence over
  `:form-params`.

  Options:
  * `:throw-on-error` - If true (default), throws exception on 4xx/5xx. If false, returns response.
  * `:max-error-body-size` - Max bytes of the response body kept in the
    exception thrown via `:throw-on-error` (default 1MB), the rest is
    discarded
  * `:cache-control` - `:force-network` (skip the cache), `:force-cache`
    (only use the cache, 504 if not cached) or an `okhttp3.CacheControl`
  * `:call-timeout` - Timeout for this call (in ms), overriding the client's
    `:call-timeout`. Covers the whole call, including reading the body. For
    other client options, derive a client with `(client client opts)`
  * `:response-body-decoder` - Decoding strategy for :body:
    * `:string` (default) - eager, decoded using the response charset
    * `:bytes` - eager byte array
    * `:input-stream` - eager copy, safe to leave unclosed
    * `:byte-stream` - lazy stream over the connection, the caller MUST close
      it (e.g. `with-open`) or the connection leaks. On errors thrown via
      `:throw-on-error` the body is read eagerly instead, up to
      `:max-error-body-size`

  Returns:
  * Ring response map: {:status int, :headers map, :body value, :url string,
    :protocol string, :cache-status keyword}. `:url` is the final URL after
    redirects, `:protocol` the negotiated protocol (e.g. \"http/1.1\",
    \"h2\"), `:cache-status` one of `:hit`, `:conditional-hit` (revalidated
    with a 304) or `:miss`. Headers with multiple values are vectors

  Example:
    (request {:method :get :url \"https://httpbin.org/get\"})
    (request client {:method :post :url \"https://api.com\" :headers {\"Content-Type\" \"application/json\"} :body \"{...}\"})
  "
  ([request-map]
   (request @default-client request-map))
  ([^OkHttpClient client request-map]
   (let [{:as opts :keys [call-timeout response-body-decoder]} (into request-options request-map)]
     (try
       (when-not (contains? response/body-decoders response-body-decoder)
         (throw (ex-info "Unknown response body decoder"
                         {:type :exoscale.ex/incorrect
                          :response-body-decoder response-body-decoder})))
       (let [call (.newCall client (request/build opts))]
         (when call-timeout
           (.timeout (.timeout call) (long call-timeout) TimeUnit/MILLISECONDS))
         (response/build (.execute call) opts))
       (finally
         ;; streams are only closed by okhttp once written, this covers
         ;; dropped bodies and failures before or during the call
         (run! #(.close ^InputStream %) (request/input-streams opts)))))))

(defmacro def-http-method [method]
  (let [client (vary-meta 'client assoc :tag okhttp3.OkHttpClient)]
    `(defn ~(symbol method)
       ~(format "Performs a %s http request via `client`, using `request-map` as payload.
   Returns a ring response map

  Options:
  * `:throw-on-error` - defaults to true

  * `:response-body-decoder` - `:string` (default), `:bytes`,
  `:input-stream` (eager copy) or `:byte-stream` (lazy, the caller MUST close
  it). See `request`"
                (str/upper-case (name method)))
       ([~'request-map] (request @default-client (assoc ~'request-map :method ~method)))
       ([~client ~'request-map]
        (request ~client (assoc ~'request-map :method ~method))))))

(def-http-method :get)
(def-http-method :post)
(def-http-method :put)
(def-http-method :patch)
(def-http-method :options)
(def-http-method :trace)
(def-http-method :head)
(def-http-method :delete)
(def-http-method :connect)

(defn shutdown!
  "Closes all connections and releases resources for the provided OkHttpClient instance.
   This will:
   - Evict all connections from the internal connection pool
   - Shutdown the underlying executor service
   - Close the cache, if present
   Call this when you are done with an OkHttpClient to avoid resource leaks.
   Clients derived via `(client client opts)` share their connection pool and
   dispatcher with the client they derive from, so shutting down one shuts
   down both. Do not call it on `default-client`."
  [^OkHttpClient client]
  (-> client .connectionPool .evictAll)
  (-> client .dispatcher .executorService .shutdown)
  (when-let [cache (.cache client)]
    (.close cache))
  client)
