# Getting started

ok-http is a small Clojure HTTP client on top of
[OkHttp](https://square.github.io/okhttp/). Requests and responses are plain
Ring-style maps.

## Installation

Add the dependency to `deps.edn`, using the latest version from
[Clojars](https://clojars.org/com.s-exp/ok-http):

```clojure
com.s-exp/ok-http {:mvn/version "<version>"}
```

ok-http requires Clojure 1.12 or later.

## First request

```clojure
(require '[s-exp.ok-http :as http])

(http/request {:method :get :url "https://httpbin.org/get"})
;; => {:status 200
;;     :headers {"content-type" "application/json", ...}
;;     :body "{...}"
;;     :url "https://httpbin.org/get"
;;     :protocol "h2"}
```

Without a client argument, requests go through `http/default-client`, a shared
client created on first use with OkHttp's defaults.

## Method helpers

Each HTTP method has a helper that sets `:method` for you: `get`, `post`,
`put`, `patch`, `delete`, `head`, `options`, `trace`, `connect`.

```clojure
(http/get {:url "https://httpbin.org/get"})

(http/post {:url "https://httpbin.org/post"
            :headers {"content-type" "application/json"}
            :body "{\"foo\": \"bar\"}"})
```

## Using your own client

Create a client when you need non-default settings, and pass it as the first
argument:

```clojure
(def client (http/client {:connect-timeout 2000 :read-timeout 5000}))

(http/request client {:method :get :url "https://httpbin.org/get"})
(http/get client {:url "https://httpbin.org/get"})
```

Clients are thread-safe and meant to be long-lived: create one per
configuration and reuse it. See [Clients](clients.md).

## Next

* [Requests](requests.md): URL, query parameters, headers, bodies, forms, multipart
* [Responses](responses.md): the response map and body decoders
* [Errors](errors.md): status errors, exception types, network failures
* [Clients](clients.md): options, timeouts, TLS, proxies, interceptors, lifecycle
