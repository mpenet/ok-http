# Errors

## Status errors

By default, a response whose status is not a success throws an `ex-info`. The
statuses treated as success are 200–208, 226, 300–304, 307 and 308 (see
`s-exp.ok-http.response/ok-status`). Redirects are normally followed by the
client, so apart from 304 you only see 3xx responses when redirects are
disabled.

The exception data holds the response:

```clojure
(try
  (http/get {:url "https://httpbin.org/status/404"})
  (catch clojure.lang.ExceptionInfo e
    (let [{:keys [type response]} (ex-data e)]
      [type (:status response) (:body response)])))
;; => [:s-exp.ok-http.response/not-found 404 "..."]
```

To get error responses back as values instead, set `:throw-on-error false`:

```clojure
(http/get {:url "https://httpbin.org/status/404" :throw-on-error false})
;; => {:status 404 ...}
```

## Exception types

`:type` in the exception data depends on the status:

| Status | `:type` | Message |
|---|---|---|
| 400 | `:s-exp.ok-http.response/incorrect` | Bad Request |
| 401 | `:s-exp.ok-http.response/forbidden` | Unauthorized |
| 403 | `:s-exp.ok-http.response/forbidden` | Forbidden |
| 404 | `:s-exp.ok-http.response/not-found` | Not Found |
| 405 | `:s-exp.ok-http.response/unsupported` | Method Not Allowed |
| 409 | `:s-exp.ok-http.response/conflict` | Conflict |
| 429 | `:s-exp.ok-http.response/busy` | Too Many Requests |
| 500 | `:s-exp.ok-http.response/fault` | Internal Server Error |
| 501 | `:s-exp.ok-http.response/unsupported` | Not Implemented |
| 502 | `:s-exp.ok-http.response/unavailable` | Bad Gateway |
| 503 | `:s-exp.ok-http.response/busy` | Service Unavailable |
| 504 | `:s-exp.ok-http.response/unavailable` | Gateway Timeout |
| any other | `:s-exp.ok-http.response/fault` | HTTP Response |

Each type derives from the matching
[exoscale.ex](https://github.com/exoscale/ex) category (`:exoscale.ex/not-found`,
`:exoscale.ex/busy`, ...), so you can catch whole categories with
`exoscale.ex/try+`:

```clojure
(require '[exoscale.ex :as ex])

(ex/try+
  (http/get {:url "https://httpbin.org/status/503"})
  (catch :exoscale.ex/busy {:keys [response]}
    ;; 429 or 503: back off and retry later
    (:status response)))
```

## Error bodies

The body in the exception data is decoded with the request's
`:response-body-decoder`, but it is always read eagerly and capped at
`:max-error-body-size` bytes (1MB by default); the rest is discarded. This
keeps a huge error page from filling memory, and means there is nothing to
close, even with `:byte-stream`.

```clojure
(http/get {:url "https://example.com/api" :max-error-body-size 4096})
```

The cap only applies to errors that throw. With `:throw-on-error false`, the
body is decoded like any other response.

## Network and input errors

Failures that happen before a response arrives are thrown as they come from
the JVM or OkHttp, not as `ex-info`:

| Situation | Exception |
|---|---|
| Connection refused | `java.net.ConnectException` |
| Host can't be resolved | `java.net.UnknownHostException` |
| Connect, read or write timeout | `java.net.SocketTimeoutException` |
| `:call-timeout` expired | `java.io.InterruptedIOException` |
| Stream body read failure (`:byte-stream`) | `java.io.IOException` |
| Invalid `:url` | `IllegalArgumentException` |
| Unknown `:response-body-decoder` | `ex-info`, type `:exoscale.ex/incorrect` |

All the network failures are subclasses of `java.io.IOException`.
