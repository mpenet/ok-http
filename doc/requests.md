# Requests

A request is a map passed to `http/request` (or a method helper such as
`http/get`).

```clojure
(http/request {:method :post
               :url "https://httpbin.org/post"
               :query-params {:page 1}
               :headers {"content-type" "application/json"}
               :body "{\"foo\": \"bar\"}"})
```

| Key | Description |
|---|---|
| `:url` | Absolute URL string. Required |
| `:method` | Keyword, defaults to `:get`. Any keyword works, e.g. `:propfind` is sent as `PROPFIND` |
| `:query-params` | Map of query parameters added to the URL |
| `:headers` | Map of header names to values |
| `:body` | Request body, see [Bodies](#bodies) |
| `:form-params` | Map of form fields, see [Forms](#forms) |
| `:multipart` | Sequence of parts, see [Multipart](#multipart) |
| `:call-timeout` | Deadline for this call in ms, see [Per-request timeout](#per-request-timeout) |

The same map also carries response options (`:response-body-decoder`,
`:throw-on-error`, `:max-error-body-size`), described in
[Responses](responses.md) and [Errors](errors.md).

## URL and query parameters

`:query-params` values are added to whatever query string `:url` already has.
Keys and values can be strings, keywords, symbols or anything else (converted
with `str`). A sequential value adds the parameter once per element:

```clojure
(http/get {:url "https://httpbin.org/get?a=1"
           :query-params {:b "x y" :c [1 2]}})
;; GET https://httpbin.org/get?a=1&b=x%20y&c=1&c=2
```

An invalid `:url` throws `IllegalArgumentException` before anything is sent.

## Headers

Header names and values follow the same conversion rules as query parameters.
A sequential value sends the header once per element:

```clojure
{:headers {:accept "application/json"
           "x-tag" ["a" "b"]}}
```

## Bodies

`:body` accepts:

| Type | Sent as |
|---|---|
| `String` | UTF-8 text |
| `byte[]` | raw bytes |
| `java.io.File` | file contents, with a known length |
| `java.io.InputStream` | streamed, length unknown (chunked) |
| `okhttp3.RequestBody` | as is |
| `nil` | no body |
| anything else | `(str body)` |

The body's content type is taken from the `content-type` header, and defaults
to `application/octet-stream`.

`InputStream` bodies (including multipart contents) are always closed by the
time `request` returns or throws, whether or not the body was sent. Streams
can only be sent once, so OkHttp does not retry requests with a stream body.

Methods differ in how they treat bodies:

* `:get` and `:head` never send a body. A `:body` passed to them is dropped.
* `:post`, `:put` and `:patch` always send one: without `:body` they send an
  empty body.

## Forms

`:form-params` sends an `application/x-www-form-urlencoded` body. Sequential
values repeat the field:

```clojure
(http/post {:url "https://httpbin.org/post"
            :form-params {:name "ok http" :tags ["a" "b"]}})
;; body: name=ok+http&tags=a&tags=b
```

## Multipart

`:multipart` sends a `multipart/form-data` body. Each part is a map:

| Key | Description |
|---|---|
| `:name` | Field name. Required |
| `:content` | Part content, anything accepted by `:body` |
| `:filename` | Optional file name |
| `:content-type` | Optional content type of the part |

```clojure
(http/post {:url "https://httpbin.org/post"
            :multipart [{:name "title" :content "Quarterly report"}
                        {:name "file"
                         :content (java.io.File. "report.pdf")
                         :filename "report.pdf"
                         :content-type "application/pdf"}]})
```

A part with string content and no `:filename` or `:content-type` is sent as a
plain form field.

When several are given, `:body` takes precedence over `:multipart`, which
takes precedence over `:form-params`.

## Per-request timeout

`:call-timeout` sets a deadline in ms for a single call, overriding the
client's `:call-timeout`. It covers the whole call: connecting, sending the
request and reading the response body. When it expires the call fails with
`java.io.InterruptedIOException`.

```clojure
(http/get {:url "https://httpbin.org/delay/5" :call-timeout 1000})
```

Other client options cannot be set per request. To change them for some
calls, [derive a client](clients.md#deriving-clients).
