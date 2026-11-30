# Clients

A client is an `okhttp3.OkHttpClient`. It owns a connection pool and a thread
pool, and is safe to share between threads. Create one per configuration and
reuse it: creating a client per request wastes connections and threads.

```clojure
(def client (http/client {:connect-timeout 2000
                          :read-timeout 5000
                          :follow-redirects false}))

(http/get client {:url "https://httpbin.org/get"})
```

Requests made without a client use `http/default-client`, created on first
use with OkHttp's defaults.

## Options

| Option | Description |
|---|---|
| `:call-timeout` | Deadline for a whole call in ms. Default: none |
| `:connect-timeout` | Connect timeout in ms. Default: 10s |
| `:read-timeout` | Max time between two reads in ms. Default: 10s |
| `:write-timeout` | Max time between two writes in ms. Default: 10s |
| `:follow-redirects` | Follow redirects. Default: `true` |
| `:follow-ssl-redirects` | Follow redirects between http and https. Default: `true` |
| `:retry-on-connection-failure` | Retry on connectivity problems. Default: `true` |
| `:protocols` | Protocols to use, see [Protocols](#protocols) |
| `:tls` | TLS configuration, from PEM files or an `SSLContext`, see [TLS](#tls) |
| `:ssl-socket-factory` | `[ssl-socket-factory trust-manager]` tuple, see [TLS](#tls) |
| `:hostname-verifier` | `javax.net.ssl.HostnameVerifier` |
| `:proxy` | Proxy, see [Proxies](#proxies) |
| `:proxy-selector` | `java.net.ProxySelector` |
| `:proxy-authenticator` | `okhttp3.Authenticator` answering proxy auth challenges |
| `:authenticator` | `okhttp3.Authenticator` answering server auth challenges |
| `:add-interceptors` | Sequence of `okhttp3.Interceptor`, see [Interceptors](#interceptors) |
| `:add-network-interceptors` | Sequence of `okhttp3.Interceptor` |
| `:event-listener` | `okhttp3.EventListener` |
| `:event-listener-factory` | `okhttp3.EventListener$Factory` |
| `:cache` | HTTP cache, see [Caching](#caching) |
| `:connection-pool` | `okhttp3.ConnectionPool`, or map of `:max-idle-connections` and `:keepalive-duration` (ms) |
| `:dispatcher` | `okhttp3.Dispatcher`, or map of `:executor`, `:max-requests`, `:max-requests-per-host` |

Unknown options are ignored. `:brotli true` throws: Brotli support is
currently disabled.

## Timeouts

`:connect-timeout`, `:read-timeout` and `:write-timeout` bound individual
network operations: a slow but steady download never trips `:read-timeout`.
`:call-timeout` bounds the whole call, including reading the body, and is the
one to use for an overall deadline. It can also be set per request, see
[Per-request timeout](requests.md#per-request-timeout).

## Deriving clients

`(http/client base opts)` creates a client with `base`'s settings plus
`opts`. Derived clients share `base`'s connection pool and thread pool, so
they are cheap to create. Use them for calls that need different settings:

```clojure
(def base (http/client {:read-timeout 5000}))

(def no-redirects (http/client base {:follow-redirects false}))
(def slow-api (http/client base {:read-timeout 60000}))

(http/get no-redirects {:url "https://httpbin.org/redirect/1"})
;; => {:status 302 ...}
```

Derive from the default client the same way:

```clojure
(http/client @http/default-client {:read-timeout 60000})
```

## Caching

Caching is off by default, including on `http/default-client`. Clients
derived from a client with a cache share its cache.

`:cache` enables OkHttp's HTTP cache, stored on disk. It takes a map of
`:directory` (path string or `java.io.File`) and `:max-size` in bytes, both
required, or an `okhttp3.Cache`:

```clojure
(def client (http/client {:cache {:directory "/var/cache/my-app/http"
                                  :max-size (* 50 1024 1024)}}))
```

The cache follows the HTTP caching headers sent by servers (`Cache-Control`,
`ETag`, `Last-Modified`...): fresh responses are served without hitting the
network, stale ones are revalidated with a conditional request. Only responses
that are read entirely are stored, which the eager body decoders always do.

Use a different directory for each cache: two caches must not share one.
OkHttp doesn't detect it, and the caches silently lose entries and exceed
`:max-size` over time. Each `:cache` map creates a new cache, so give it to a
base client once and derive from that client, rather than passing the map
again to derived clients. The same applies across processes: app instances
sharing a volume each need their own cache directory.
`http/shutdown!` closes the client's cache. To bypass or force the cache for a
single request, see [Cache control](requests.md#cache-control). Each
response's `:cache-status` tells whether it was served from the cache, see
[Cache status](responses.md#cache-status).

## TLS

`:tls` takes a map, in one of two forms: PEM files, or an `SSLContext` you
built. Without `:tls`, the client uses the JVM's default TLS setup.

### PEM files

```clojure
;; trust only a private CA
(http/client {:tls {:ca "ca.pem"}})

;; client certificate, trusting the JVM's default CAs
(http/client {:tls {:cert "client.pem" :key "client.key"}})

;; client certificate, trusting a private CA
(http/client {:tls {:ca "ca.pem" :cert "client.pem" :key "client.key"}})
```

`:key` must be an unencrypted PKCS#8 PEM key (`-----BEGIN PRIVATE KEY-----`)
using RSA, EC (named curve) or EdDSA, and requires `:cert`. Convert other
formats with `openssl pkcs8 -topk8 -nocrypt -in key.pem -out key.pkcs8.pem`. `:cert` can hold the
full certificate chain.

When `:ca` is given, only the certificates it contains are trusted. It can
hold several, e.g. a CA bundle.

### SSLContext

For anything else, build an `SSLContext` and pass it as `:ssl-context` in the
`:tls` map:

```clojure
(http/client {:tls {:ssl-context my-ssl-context}})

;; the context was initialized with custom trust managers
(http/client {:tls {:ssl-context my-ssl-context
                    :trust-manager my-trust-manager}})
```

OkHttp needs the `X509TrustManager` matching the context, for certificate
pinning and chain cleaning, and an `SSLContext` doesn't expose it. Without
`:trust-manager`, the context is paired with the JVM's default trust manager,
which matches contexts using the default trust store. When the context trusts
other CAs, pass the trust manager it was initialized with.

The two forms can't be mixed: a `:tls` map with both `:ssl-context` and PEM
files, or `:trust-manager` without `:ssl-context`, throws an `ex-info` of type
`:exoscale.ex/incorrect`.

### SSLSocketFactory

When you have an `SSLSocketFactory` rather than a context, pass it with its
trust manager as `:ssl-socket-factory`:

```clojure
(http/client {:ssl-socket-factory [my-socket-factory my-trust-manager]})
```

## Proxies

`:proxy` takes a `java.net.Proxy`, or a map of `:host`, `:port` and `:type`
(`:http`, the default, or `:socks`):

```clojure
(http/client {:proxy {:host "proxy.internal" :port 3128}})
(http/client {:proxy {:host "proxy.internal" :port 1080 :type :socks}})
(http/client {:proxy java.net.Proxy/NO_PROXY})
```

Use `:proxy-selector` to pick a proxy per URL, and `:proxy-authenticator` for
proxies that require credentials.

## Interceptors

Interceptors see every request and response going through the client, which
makes them the place for cross-cutting concerns such as auth headers, logging
or metrics. They are `okhttp3.Interceptor` instances:

```clojure
(def auth
  (reify okhttp3.Interceptor
    (intercept [_ chain]
      (.proceed chain (-> (.request chain)
                          (.newBuilder)
                          (.header "authorization" "Bearer <token>")
                          (.build))))))

(def client (http/client {:add-interceptors [auth]}))
```

`:add-interceptors` run once per call, before redirects and retries.
`:add-network-interceptors` run for each network request, including each
redirect. See OkHttp's
[interceptors documentation](https://square.github.io/okhttp/features/interceptors/).

## Protocols

`:protocols` is a sequence of protocol names, among `"http/1.1"`, `"h2"` and
`"h2_prior_knowledge"`:

```clojure
;; HTTP/1.1 only
(http/client {:protocols ["http/1.1"]})

;; cleartext HTTP/2, for servers known to support it
(http/client {:protocols ["h2_prior_knowledge"]})
```

The list must contain `"http/1.1"`, unless it is exactly
`["h2_prior_knowledge"]`.

## Custom options

Options are handled by the `s-exp.ok-http.options/set-option!` multimethod,
which receives the `OkHttpClient$Builder`, the option key and its value, and
must return the builder. Add a method to support any other builder setting:

```clojure
(require '[s-exp.ok-http.options :as options])

(defmethod options/set-option! :cookie-jar
  [^okhttp3.OkHttpClient$Builder b _ jar]
  (.cookieJar b jar))

(http/client {:cookie-jar my-cookie-jar})
```

## Shutting down

`http/shutdown!` evicts the client's pooled connections, shuts down its
thread pool and closes its cache. Call it when you are done with a client you
created:

```clojure
(http/shutdown! client)
```

A derived client shares its pool and thread pool with its base, so calling
`shutdown!` on one shuts down both. Only shut down base clients, once
nothing uses them or the clients derived from them. Never shut down
`http/default-client`.
