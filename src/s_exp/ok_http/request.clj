(ns s-exp.ok-http.request
  (:require [clojure.string :as str]
            [s-exp.ok-http.headers :as h]
            [s-exp.ok-http.util :as u])
  (:import (java.io File FileInputStream InputStream)
           (okhttp3 CacheControl
                    FormBody$Builder
                    HttpUrl
                    MediaType
                    MultipartBody
                    MultipartBody$Builder
                    Request
                    Request$Builder
                    RequestBody)
           (okio BufferedSink Okio)))

(set! *warn-on-reflection* true)

(defprotocol ToBody
  (to-body [body opts]))

(def default-media-type (MediaType/parse "application/octet-stream"))

(defn- stream-body
  ^RequestBody [^InputStream body ^MediaType media-type]
  (proxy [RequestBody] []
    (contentType [] media-type)
    (contentLength [] -1)
    (isOneShot [] true)
    (writeTo [sink]
      (with-open [src (Okio/source body)]
        (.writeAll ^BufferedSink sink src)))))

(extend-protocol ToBody
  byte/1
  (to-body [^bytes/1 body ^MediaType media-type]
    (RequestBody/create media-type body))

  RequestBody
  (to-body [^RequestBody b ^MediaType _media-type]
    b)

  FileInputStream
  (to-body [^FileInputStream body ^MediaType media-type]
    (RequestBody/create (.getFD body) media-type))

  InputStream
  (to-body [^InputStream body ^MediaType media-type]
    (stream-body body media-type))

  String
  (to-body [^String body ^MediaType media-type]
    (RequestBody/create media-type ^String body))

  File
  (to-body [^File body ^MediaType media-type]
    (RequestBody/create media-type ^File body))

  Object
  (to-body [body ^MediaType media-type]
    (to-body (str body) media-type))

  nil
  (to-body [_body ^MediaType _media-type]
    nil))

(defn request-method
  [method]
  (case method
    :get "GET"
    :post "POST"
    :put "PUT"
    :delete "DELETE"
    :head "HEAD"
    :patch "PATCH"
    :options "OPTIONS"
    (-> method name str/upper-case)))

(defn body-for-method
  [method body]
  (case method
    (:post :put :patch :proppatch :report)
    (or body RequestBody/EMPTY)
    (:head :get) nil
    body))

(defn media-type
  ^MediaType [content-type]
  (if content-type
    (MediaType/parse content-type)
    default-media-type))

(defn form-body
  ^RequestBody [form-params]
  (let [b (FormBody$Builder/new)]
    (run! (fn [[k v]]
            (let [k (u/any->str k)]
              (if (sequential? v)
                (run! #(.add b k (u/any->str %)) v)
                (.add b k (u/any->str v)))))
          form-params)
    (.build b)))

(defn multipart-body
  "Builds a multipart/form-data body from `parts`, maps of `:name`,
  `:content` (anything accepted as a request body), and optional
  `:filename`, `:content-type`."
  ^RequestBody [parts]
  (let [b (doto (MultipartBody$Builder/new)
            (.setType MultipartBody/FORM))]
    (run! (fn [{:as part :keys [name content filename content-type]}]
            (when-not (and (some? name) (some? content))
              (throw (ex-info "Invalid multipart part, :name and :content are required"
                              {:type :exoscale.ex/incorrect
                               :part part})))
            (let [name (u/any->str name)]
              (if (and (string? content) (nil? filename) (nil? content-type))
                (.addFormDataPart b name ^String content)
                (.addFormDataPart b
                                  name
                                  ^String filename
                                  ^RequestBody (to-body content (media-type content-type))))))
          parts)
    (.build b)))

(defn input-streams
  "InputStreams of a request map, from `:body` and `:multipart` contents."
  [{:keys [body multipart]}]
  (filter #(instance? InputStream %)
          (cons body (map :content multipart))))

(defn cache-control
  ^CacheControl [v]
  (cond
    (instance? CacheControl v) v
    (= :force-network v) CacheControl/FORCE_NETWORK
    (= :force-cache v) CacheControl/FORCE_CACHE
    :else (throw (ex-info "Unknown cache control"
                          {:type :exoscale.ex/incorrect
                           :cache-control v}))))

(defn add-query-parameters
  ^HttpUrl [^HttpUrl http-url query-params]
  (let [b (.newBuilder http-url)]
    (run! (fn [[k v]]
            (let [k (u/any->str k)]
              (if (sequential? v)
                (run! #(.addQueryParameter b
                                           k
                                           (u/any->str %))
                      v)
                (.addQueryParameter b
                                    k
                                    (u/any->str v)))))

          query-params)
    (.build b)))

(defn build
  ^Request
  [{:as _request
    :keys [method headers url body query-params form-params multipart]
    cache-control' :cache-control
    :or {method :get}}]
  (let [method' (request-method method)
        req (Request$Builder/new)
        headers (h/map->headers headers)
        ct (.get headers "content-type")
        http-url (cond-> (HttpUrl/get ^String url)
                   (seq query-params)
                   (add-query-parameters query-params))
        body (body-for-method method
                              (cond
                                (some? body) body
                                (seq multipart) (multipart-body multipart)
                                (some? form-params) (form-body form-params)))]
    (-> (doto req
          (.method method' (to-body body (media-type ct)))
          (.headers headers)
          (.url http-url))
        ;; after .headers, which replaces all headers
        (cond-> cache-control'
          (.cacheControl (cache-control cache-control')))
        .build)))
