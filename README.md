# ok-http

Very minimal Clojure HTTP client based on [OkHttp](https://square.github.io/okhttp/),
with a Ring-style API: requests and responses are plain maps.

```clojure
(require '[s-exp.ok-http :as http])

(http/get {:url "https://httpbin.org/get"})
;; => {:status 200 :headers {...} :body "..." :url "..." :protocol "h2"}
```

## Documentation

* [Getting started](doc/getting-started.md)
* [Requests](doc/requests.md): URL, query parameters, headers, bodies, forms, multipart
* [Responses](doc/responses.md): the response map and body decoders
* [Errors](doc/errors.md): status errors, exception types, network failures
* [Clients](doc/clients.md): options, timeouts, TLS, proxies, interceptors, lifecycle
* [API reference](API.md)

## Installation

ok-http is [available on Clojars](https://clojars.org/com.s-exp/ok-http).

Add this to your dependencies:

[![Clojars Project](https://img.shields.io/clojars/v/com.s-exp/ok-http.svg?include_prereleases)](https://clojars.org/com.s-exp/ok-http)

## License

Copyright © 2025 [S-Exp](https://s-exp.com)

Distributed under the Eclipse Public License version 1.0.
