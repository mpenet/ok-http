# Table of contents
-  [`s-exp.ok-http`](#s-exp.ok-http) 
    -  [`client`](#s-exp.ok-http/client) - Creates new <code>client</code> from <code>opts</code> or creates a new <code>client</code> from a <code>client</code>, copying it's settings and extra <code>opts</code>.
    -  [`client-options`](#s-exp.ok-http/client-options)
    -  [`def-http-method`](#s-exp.ok-http/def-http-method)
    -  [`default-client`](#s-exp.ok-http/default-client)
    -  [`request`](#s-exp.ok-http/request) - Performs an HTTP request using the provided OkHttp client and a request map.
    -  [`request-options`](#s-exp.ok-http/request-options)
    -  [`shutdown!`](#s-exp.ok-http/shutdown!) - Closes all connections and releases resources for the provided OkHttpClient instance.

-----
# <a name="s-exp.ok-http">s-exp.ok-http</a>






## <a name="s-exp.ok-http/client">`client`</a><a name="s-exp.ok-http/client"></a>
``` clojure

(client client opts)
(client opts)
(client)
```

Creates new [[[`client`](#s-exp.ok-http/client)](#s-exp.ok-http/client)](#s-exp.ok-http/client) from `opts` or creates a new [[[`client`](#s-exp.ok-http/client)](#s-exp.ok-http/client)](#s-exp.ok-http/client) from a [[[`client`](#s-exp.ok-http/client)](#s-exp.ok-http/client)](#s-exp.ok-http/client),
  copying it's settings and extra `opts`. Returned client can be used with
  [`request`](#s-exp.ok-http/request).

  Options:

  * `:call-timeout` (in ms)
  * `:read-timeout` (in ms)
  * `:write-timeout` (in ms)
  * `:connect-timeout` (in ms)
  * `:protocols` - sequence of "http/1.1", "h2", "h2_prior_knowledge". Must
    contain "http/1.1" (e.g. `["h2" "http/1.1"]`), unless it is exactly
    `["h2_prior_knowledge"]` for cleartext HTTP/2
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
  * `:add-interceptors`
<p><sub><a href="https://github.com/mpenet/ok-http/blob/main/src/s_exp/ok_http.clj#L17-L64">Source</a></sub></p>

## <a name="s-exp.ok-http/client-options">`client-options`</a><a name="s-exp.ok-http/client-options"></a>



<p><sub><a href="https://github.com/mpenet/ok-http/blob/main/src/s_exp/ok_http.clj#L15-L15">Source</a></sub></p>

## <a name="s-exp.ok-http/def-http-method">`def-http-method`</a><a name="s-exp.ok-http/def-http-method"></a>
``` clojure

(def-http-method method)
```
Function.
<p><sub><a href="https://github.com/mpenet/ok-http/blob/main/src/s_exp/ok_http.clj#L145-L160">Source</a></sub></p>

## <a name="s-exp.ok-http/default-client">`default-client`</a><a name="s-exp.ok-http/default-client"></a>



<p><sub><a href="https://github.com/mpenet/ok-http/blob/main/src/s_exp/ok_http.clj#L66-L66">Source</a></sub></p>

## <a name="s-exp.ok-http/request">`request`</a><a name="s-exp.ok-http/request"></a>
``` clojure

(request request-map)
(request client request-map)
```

Performs an HTTP request using the provided OkHttp client and a request map.
  Returns a Ring-style response map containing keys such as :status, :headers, :body.

  Arguments:
  * [`client`](#s-exp.ok-http/client) (okhttp3.OkHttpClient): Optional, if not provided the default client is used.
  * `request-map` (map): Map describing request parameters.

  Supported keys in `request-map`:
  * `:method` - HTTP method keyword (:get, :post, etc), defaults to :get
  * `:url` - Absolute URL string (required)
  * `:headers` - Map of header names to values
  * `:body` - Request body (string, bytes, stream, file, etc.). InputStream
    bodies (including `:multipart` contents) are always closed by the time
    [`request`](#s-exp.ok-http/request) returns or throws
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
    redirects, `:protocol` the negotiated protocol (e.g. "http/1.1",
    "h2"), `:cache-status` one of `:hit`, `:conditional-hit` (revalidated
    with a 304) or `:miss`. Headers with multiple values are vectors

  Example:
    (request {:method :get :url "https://httpbin.org/get"})
    (request client {:method :post :url "https://api.com" :headers {"Content-Type" "application/json"} :body "{...}"})
  
<p><sub><a href="https://github.com/mpenet/ok-http/blob/main/src/s_exp/ok_http.clj#L73-L143">Source</a></sub></p>

## <a name="s-exp.ok-http/request-options">`request-options`</a><a name="s-exp.ok-http/request-options"></a>



<p><sub><a href="https://github.com/mpenet/ok-http/blob/main/src/s_exp/ok_http.clj#L68-L71">Source</a></sub></p>

## <a name="s-exp.ok-http/shutdown!">`shutdown!`</a><a name="s-exp.ok-http/shutdown!"></a>
``` clojure

(shutdown! client)
```

Closes all connections and releases resources for the provided OkHttpClient instance.
   This will:
   - Evict all connections from the internal connection pool
   - Shutdown the underlying executor service
   - Close the cache, if present
   Call this when you are done with an OkHttpClient to avoid resource leaks.
   Clients derived via `(client client opts)` share their connection pool and
   dispatcher with the client they derive from, so shutting down one shuts
   down both. Do not call it on [`default-client`](#s-exp.ok-http/default-client).
<p><sub><a href="https://github.com/mpenet/ok-http/blob/main/src/s_exp/ok_http.clj#L172-L187">Source</a></sub></p>
