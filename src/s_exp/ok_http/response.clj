(ns s-exp.ok-http.response
  (:require [exoscale.ex :as ex]
            [s-exp.ok-http.headers :as h])
  (:import (java.io ByteArrayInputStream)
           (okhttp3 Response
                    ResponseBody)))

(set! *warn-on-reflection* true)

(defmulti response->ex-info!
  "Throws the matching exception for status HTTP response.
  Clients are expected to have already handled success status codes."
  :status)

(defn- ex!
  [type message response]
  (throw (ex-info message
                  {:type type
                   :response response})))

(defmacro def-response->ex [status type message]
  `(do
     (ex/derive ~type ~(keyword "exoscale.ex" (name type)))
     (defmethod response->ex-info! ~status
       [response#]
       (ex! ~type ~message response#))))

(def-response->ex :default :s-exp.ok-http.response/fault "HTTP Response")
(def-response->ex 400 :s-exp.ok-http.response/incorrect "Bad Request")
(def-response->ex 401 :s-exp.ok-http.response/forbidden "Unauthorized")
(def-response->ex 403 :s-exp.ok-http.response/forbidden "Forbidden")
(def-response->ex 404 :s-exp.ok-http.response/not-found "Not Found")
(def-response->ex 405 :s-exp.ok-http.response/unsupported "Method Not Allowed")
(def-response->ex 409 :s-exp.ok-http.response/conflict "Conflict")
(def-response->ex 429 :s-exp.ok-http.response/busy "Too Many Requests")
(def-response->ex 500 :s-exp.ok-http.response/fault "Internal Server Error")
(def-response->ex 501 :s-exp.ok-http.response/unsupported "Not Implemented")
(def-response->ex 503 :s-exp.ok-http.response/busy "Service Unavailable")
(def-response->ex 502 :s-exp.ok-http.response/unavailable "Bad Gateway")
(def-response->ex 504 :s-exp.ok-http.response/unavailable "Gateway Timeout")

(def body-decoders #{:string :bytes :byte-stream :input-stream})

(defn body
  [^ResponseBody body {:as _opts :keys [response-body-decoder]}]
  (case response-body-decoder
    :string (.string body)
    :bytes (.bytes body)
    ;; must be closed or we leak
    :byte-stream (.byteStream body)
    ;; leak proof, but it's an eager copy
    :input-stream (-> body .bytes (ByteArrayInputStream.))))

(defn cache-status
  "`:hit` when served from the cache only, `:conditional-hit` when the cached
  response was revalidated by the server (304), `:miss` otherwise."
  [^Response response]
  (let [network-response (.networkResponse response)]
    (cond
      (nil? (.cacheResponse response)) :miss
      (nil? network-response) :hit
      (= 304 (.code network-response)) :conditional-hit
      :else :miss)))

(def ok-status
  #{200 201 202 203 204 205 206 207 208 226 300 301 302 303 304 307 308})

(defn build
  [^Response response {:as opts :keys [throw-on-error max-error-body-size]}]
  (let [status (.code response)
        error? (and throw-on-error
                    (not (contains? ok-status status)))
        ;; on error path only keep the first `max-error-body-size` bytes in
        ;; memory, and release the connection so the caller doesn't inherit
        ;; an unclosed body inside ex-data
        response-body (if error?
                        (let [peeked (.peekBody response (long max-error-body-size))]
                          (.close response)
                          peeked)
                        (.body response))
        response {:status status
                  :url (str (.url (.request response)))
                  :protocol (str (.protocol response))
                  :cache-status (cache-status response)
                  :headers (h/response->map response)
                  :body (body response-body opts)}]
    (if error?
      (response->ex-info! response)
      response)))
