# ok-http

Very minimal http client based on ok-http


## Usage

RING1 style api

```clj
(require '[s-exp.ok-http :as http])

;; create a new client instance
(def client (http/client {}))

(http/request client {:method :get
                      :url "https://httpbin.org/get"})
```

## Examples

### 1. Simple GET request
```clojure
(http/request {:method :get
               :url "https://httpbin.org/get"})
```

### 2. Using a custom client
```clojure
(def my-client (http/client {:read-timeout 1000}))
(http/request my-client {:method :get :url "https://httpbin.org/get"})
```

### 3. POST with JSON body & headers
```clojure
(http/request {:method :post
               :url "https://httpbin.org/post"
               :headers {"Content-Type" "application/json"}
               :body "{\"foo\": \"bar\"}"})
```

### 4. Add query parameters
```clojure
(http/request {:method :get
               :url "https://httpbin.org/get"
               :query-params {:foo "bar" :baz [1 2]}})
```

### 5. Response body decoder
```clojure
;; default (:string) decodes the body eagerly using the response charset
(def resp (http/request {:url "https://httpbin.org/get"}))
(:body resp) ;=> ...contents as string

;; :byte-stream returns a lazy InputStream over the connection,
;; it MUST be closed or the connection leaks:
(with-open [body (:body (http/request {:url "https://httpbin.org/get"
                                       :response-body-decoder :byte-stream}))]
  (slurp body))

;; other decoders: :bytes, :input-stream (eager copy)
```

### 6. Error handling
```clojure
;; throw on 4xx/5xx by default:
(try
  (http/request {:url "https://httpbin.org/status/404"})
  (catch Exception e
    (println "Error:" (.getMessage e))))

;; the response is in (:response (ex-data e)), its body capped to
;; :max-error-body-size bytes (default 1MB)

;; to return the response (even if error status):
(http/request {:url "https://httpbin.org/status/404"
               :throw-on-error false})
```

### 7. Forms and multipart uploads
```clojure
(http/request {:method :post
               :url "https://httpbin.org/post"
               :form-params {:foo "bar" :baz [1 2]}})

(http/request {:method :post
               :url "https://httpbin.org/post"
               :multipart [{:name "title" :content "hello"}
                           {:name "file"
                            :content (java.io.File. "report.pdf")
                            :filename "report.pdf"
                            :content-type "application/pdf"}]})
```

### 8. Per-request configuration
```clojure
;; total deadline for one call, overrides the client's :call-timeout
(http/request {:url "https://httpbin.org/delay/5" :call-timeout 1000})

;; any other client option: derive a client from a base one. Derived
;; clients share the base's connection pool and dispatcher, so they are
;; cheap to create
(def base (http/client {:read-timeout 5000}))
(def no-redirects (http/client base {:follow-redirects false}))
(http/request no-redirects {:url "https://httpbin.org/redirect/1"})

;; derive from the default client the same way
(http/client @http/default-client {:read-timeout 60000})

;; don't shutdown! a derived client, it shuts down the base too
```

### 9. Proxy
```clojure
(def proxied (http/client {:proxy {:host "proxy.internal" :port 3128}}))
;; or {:type :socks ...}, or a java.net.Proxy instance
```

## Documentation

[API docs](API.md)

## Installation

ok-http is [available on Clojars](https://clojars.org/com.s-exp/ok-http).

Add this to your dependencies:

[![Clojars Project](https://img.shields.io/clojars/v/com.s-exp/ok-http.svg?include_prereleases)](https://clojars.org/com.s-exp/ok-http)

## License

Copyright © 2025 [S-Exp](https://s-exp.com)

Distributed under the Eclipse Public License version 1.0.
