# Responses

`http/request` returns a map:

| Key | Description |
|---|---|
| `:status` | Status code, e.g. `200` |
| `:headers` | Map of lower-cased header names to values |
| `:body` | Response body, decoded according to `:response-body-decoder` |
| `:url` | Final URL, after following redirects |
| `:protocol` | Negotiated protocol, e.g. `"http/1.1"` or `"h2"` |
| `:cache-status` | Whether the body came from the client's [cache](clients.md#caching), see below |

By default, error statuses throw instead of returning, see [Errors](errors.md).

## Cache status

`:cache-status` tells where the response came from:

| Value | Meaning |
|---|---|
| `:hit` | Served from the cache, without contacting the server |
| `:conditional-hit` | The server confirmed the cached response is still valid (304), the body comes from the cache |
| `:miss` | The body did not come from the cache. Always the case for clients without a cache |

## Headers

Header names are lower-cased. A header with a single value maps to a string;
a header with several values maps to a vector of strings:

```clojure
(:headers resp)
;; => {"content-type" "text/html; charset=utf-8"
;;     "set-cookie" ["a=1; Path=/" "b=2; Path=/"]}
```

## Body decoders

`:response-body-decoder`, set in the request map, controls what `:body`
contains:

| Decoder | `:body` | Reads |
|---|---|---|
| `:string` (default) | `String`, decoded with the charset from `content-type` (UTF-8 if absent) | whole body, eagerly |
| `:bytes` | `byte[]` | whole body, eagerly |
| `:input-stream` | `InputStream` over an in-memory copy | whole body, eagerly |
| `:byte-stream` | `InputStream` reading from the connection | lazily, as you read |

```clojure
(:body (http/get {:url "https://httpbin.org/bytes/16"
                  :response-body-decoder :bytes}))
;; => #object["[B" ...]
```

The eager decoders read the whole body before `request` returns and release
the connection, so there is nothing to close.

An unknown decoder throws an `ex-info` of type `:exoscale.ex/incorrect`
before the request is sent.

## Streaming large bodies

Eager decoders hold the whole body in memory. For large downloads, use
`:byte-stream` and read the stream as it arrives:

```clojure
(with-open [body (:body (http/get {:url "https://example.com/large.bin"
                                   :response-body-decoder :byte-stream}))]
  (clojure.java.io/copy body (clojure.java.io/file "large.bin")))
```

**A `:byte-stream` body must be closed**, even if you don't read it. Until
it is closed, its connection can't be reused, and leaked streams eventually
exhaust the connection pool. Use `with-open`.

The read timeouts keep applying while you read: a stalled stream throws
`java.io.IOException` from `read`.
