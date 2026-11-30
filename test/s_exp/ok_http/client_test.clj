(ns s-exp.ok-http.client-test
  (:require [clojure.test :refer [deftest is use-fixtures]]
            [s-exp.ok-http.tls :as tls]
            [s-exp.ok-http :as client]
            [s-exp.ok-http.mocks :as mocks])
  (:import
   (java.io ByteArrayInputStream File FileInputStream InputStream InterruptedIOException IOException)
   (java.net SocketTimeoutException)
   (java.util.logging Logger Level)
   (javax.net.ssl SSLContext SSLContextSpi X509TrustManager)
   (java.nio.file Files)
   (java.nio.file.attribute FileAttribute)
   (okhttp3 CacheControl OkHttpClient)))

(.setLevel (Logger/getLogger (.getName OkHttpClient)) Level/FINE)

(def ^:dynamic *client* nil)

(use-fixtures :each
  (fn [t]
    (let [c (client/client)]
      (try
        (binding [*client* c]
          (t))
        (finally
          (client/shutdown! c))))))

(defn request
  ([req] (client/request *client* req))
  ([client-opts req]
   (let [c (client/client client-opts)]
     (try
       (client/request c req)
       (finally
         (client/shutdown! c))))))

(defn- slow-stream
  "InputStream yielding `head-size` bytes, then blocking for `pause-ms`
  before yielding one more byte."
  ^InputStream [head-size pause-ms]
  (let [pos (atom 0)]
    (proxy [InputStream] []
      (read
        ([] (let [p (swap! pos inc)]
              (cond
                (<= p head-size) (int \a)
                (= p (inc head-size)) (do (Thread/sleep (long pause-ms))
                                          (int \b))
                :else -1)))
        ([^bytes buf]
         (.read ^InputStream this buf 0 (alength buf)))
        ([^bytes buf off len]
         (let [b (.read ^InputStream this)]
           (if (neg? b)
             -1
             (do (aset-byte buf off (unchecked-byte b))
                 1))))))))

(defn- tracked-stream
  "Returns `[stream closed]`, `closed` being an atom set to true once
  `stream` is closed."
  []
  (let [closed (atom false)]
    [(proxy [ByteArrayInputStream] [(.getBytes "payload")]
       (close []
         (reset! closed true)
         (proxy-super close)))
     closed]))

(defn- routes
  [{:keys [uri request-method]}]
  (cond
    (= "/404" uri) {:status 404 :body "nope"}
    (= :post request-method) {:status 405 :body "nope"}
    :else {:status 200 :body "ok"}))

(deftest test-simple-requests-roundtrip
  (mocks/with-server 1234 routes
    (is (= 200 (:status (request {:method :get :url "http://localhost:1234"}))))

    (is (= 200 (:status (request {:method :get :url "http://localhost:1234"
                                  :headers
                                  {:foo "bar"
                                   "bar" 1
                                   "bars" [1 2 ""]}}))))

    (is (= 200 (:status (request {:method :get :url "http://localhost:1234" :body "test"}))))

    (is (thrown-with-msg? clojure.lang.ExceptionInfo #"Not Found"
                          (request {:method :get :url "http://localhost:1234/404"}))
        "errors are mapped correctly for GET")

    (is (thrown-with-msg? clojure.lang.ExceptionInfo #"Method Not Allowed"
                          (request {:method :post :url "http://localhost:1234"
                                    :body ""}))
        "errors are mapped correctly for POST")

    (is (= 405 (:status (request {:method :post :url "http://localhost:1234"
                                  :body ""
                                  :throw-on-error false})))
        "disabling the throw opts")))

(deftest test-get-body
  (mocks/with-server 1234 (constantly {:status 200
                                       :body "Some value"})
    (let [{:keys [status body]}
          (request {:method :get
                    :url "http://localhost:1234"
                    :body nil
                    :response-body-decoder :string})]
      (is (= 200 status))
      (is (= "Some value" body)))

    (let [{:keys [status body]}
          (client/get *client*
                      {:url "http://localhost:1234"
                       :body nil
                       :response-body-decoder :string})]
      (is (= 200 status))
      (is (= "Some value" body))))

  (mocks/with-server 1234 (fn [_]
                            {:status 200
                             :body "Some value"})
    (let [{:keys [status body]}
          (request {:method :get
                    :url "http://localhost:1234"
                    :body "asdf"
                    :response-body-decoder :string})]
      (is (= 200 status))
      (is (= "Some value" body)))))

(deftest test-timeout
  (mocks/with-server 1234 (fn [_]
                            (Thread/sleep 500)
                            {:status 200 :body "late"})
    (is (thrown? SocketTimeoutException
                 (request {:read-timeout 50}
                          {:method :get :url "http://localhost:1234"})))))

(deftest test-body-handler
  (mocks/with-server 1234 (constantly {:status 200
                                       :body "Some value"})
    (let [{:keys [status body]} (request {:method :get
                                          :url "http://localhost:1234"
                                          :response-body-decoder :string})]
      (is (= 200 status))
      (is (= "Some value" body)))))

(deftest test-string-body-charset
  (mocks/with-server 1234 (constantly {:status 200
                                       :headers {"Content-Type" "text/plain; charset=ISO-8859-1"}
                                       :body (ByteArrayInputStream. (.getBytes "café" "ISO-8859-1"))})
    (is (= "café" (:body (request {:method :get
                                   :url "http://localhost:1234"
                                   :response-body-decoder :string}))))))

(deftest test-default-response-body-decoder
  (mocks/with-server 1234 (constantly {:status 200 :body "Some value"})
    (is (= "Some value" (:body (request {:method :get
                                         :url "http://localhost:1234"}))))))

(deftest test-request-stream-body-closed
  (mocks/with-server 1234 (constantly {:status 200 :body "ok"})
    (let [[s closed] (tracked-stream)]
      (request {:method :post :url "http://localhost:1234" :body s})
      (is @closed "closed once sent"))

    (let [[s closed] (tracked-stream)]
      (request {:method :get :url "http://localhost:1234" :body s})
      (is @closed "closed when the method doesn't send a body")))

  (let [[s closed] (tracked-stream)]
    (is (thrown? IOException
                 (request {:method :post :url "http://localhost:1" :body s})))
    (is @closed "closed when the connection fails"))

  (let [[s closed] (tracked-stream)]
    (is (thrown? IllegalArgumentException
                 (request {:method :post :url "not a url" :body s})))
    (is @closed "closed when the request can't be built")))

(defn- echo
  [{:keys [body headers]}]
  {:status 200
   :headers {"X-Content-Type" (get headers "content-type" "")}
   :body (slurp body)})

(deftest test-form-params
  (mocks/with-server 1234 echo
    (let [{:keys [headers body]} (request {:method :post
                                           :url "http://localhost:1234"
                                           :form-params {:a 1 "b" ["x" "y z"]}})]
      (is (= "a=1&b=x&b=y+z" body))
      (is (= "application/x-www-form-urlencoded" (get headers "x-content-type"))))

    (is (= "" (:body (request {:method :post
                               :url "http://localhost:1234"
                               :form-params {}}))))

    (is (= "a" (:body (request {:method :post
                                :url "http://localhost:1234"
                                :form-params {:a 1}
                                :body "a"})))
        "body always takes over if specified")))

(deftest test-multipart
  (mocks/with-server 1234 echo
    (let [f (doto (File/createTempFile "ok-http" ".txt")
              (.deleteOnExit)
              (spit "file content"))
          {:keys [headers body]} (request {:method :post
                                           :url "http://localhost:1234"
                                           :multipart [{:name "title" :content "hello"}
                                                       {:name "upload"
                                                        :content f
                                                        :filename "a.txt"
                                                        :content-type "text/plain"}
                                                       {:name "bytes" :content (.getBytes "raw")}]})]
      (is (re-find #"^multipart/form-data; boundary=" (get headers "x-content-type")))
      (is (re-find #"name=\"title\"\r\n(?s).*\r\nhello\r\n" body))
      (is (re-find #"name=\"upload\"; filename=\"a.txt\"" body))
      (is (re-find #"Content-Type: text/plain" body))
      (is (re-find #"file content" body))
      (is (re-find #"name=\"bytes\"(?s).*raw" body))))

  (let [[s closed] (tracked-stream)]
    (is (thrown? IOException
                 (request {:method :post
                           :url "http://localhost:1"
                           :multipart [{:name "s" :content s}]})))
    (is @closed "multipart stream content is closed when the connection fails")))

(deftest test-request-call-timeout
  (mocks/with-server 1234 (fn [_]
                            (Thread/sleep 300)
                            {:status 200 :body "late"})
    (is (thrown? InterruptedIOException
                 (request {:method :get
                           :url "http://localhost:1234"
                           :call-timeout 50})))
    (is (= "late" (:body (request {:method :get :url "http://localhost:1234"})))
        "timeout only applies to that request")))

(deftest test-response-url-and-protocol
  (mocks/with-server 1234 (fn [{:keys [uri]}]
                            (if (= "/redirect" uri)
                              {:status 302 :headers {"Location" "/target"} :body ""}
                              {:status 200 :body "ok"}))
    (let [{:keys [url protocol]} (request {:method :get
                                           :url "http://localhost:1234/redirect"})]
      (is (= "http://localhost:1234/target" url))
      (is (= "http/1.1" protocol)))))

(deftest test-response-headers
  (mocks/with-server 1234 (constantly {:status 200
                                       :headers {"X-Multi" ["a" "b"]
                                                 "X-Single" "c"}
                                       :body "ok"})
    (let [{:keys [headers]} (request {:method :get :url "http://localhost:1234"})]
      (is (= ["a" "b"] (get headers "x-multi")))
      (is (vector? (get headers "x-multi")))
      (is (= "c" (get headers "x-single"))))))

(deftest test-proxy
  (let [seen (atom nil)]
    (mocks/with-server 1234 (fn [{:keys [server-name]}]
                              (reset! seen server-name)
                              {:status 200 :body "proxied"})
      (is (= "proxied" (:body (request {:proxy {:host "localhost" :port 1234}}
                                       {:method :get :url "http://example.invalid/"}))))
      (is (= "example.invalid" @seen) "request was sent through the proxy")
      (is (= java.net.Proxy$Type/HTTP
             (.type (.proxy ^OkHttpClient (client/client {:proxy {:host "localhost" :port 1080}})))))
      (is (= java.net.Proxy$Type/SOCKS
             (.type (.proxy ^OkHttpClient (client/client {:proxy {:host "localhost" :port 1080 :type :socks}})))))
      (is (= java.net.Proxy/NO_PROXY
             (.proxy ^OkHttpClient (client/client {:proxy java.net.Proxy/NO_PROXY})))))))

(deftest test-unknown-response-body-decoder
  (let [hits (atom 0)]
    (mocks/with-server 1234 (fn [_] (swap! hits inc) {:status 200 :body "ok"})
      (is (thrown-with-msg? clojure.lang.ExceptionInfo #"Unknown response body decoder"
                            (request {:method :get
                                      :url "http://localhost:1234"
                                      :response-body-decoder :str})))
      (is (zero? @hits) "request is rejected before it is sent"))))

(deftest test-invalid-url
  (is (thrown? IllegalArgumentException
               (request {:method :get :url "not a url"})))
  (is (thrown? IllegalArgumentException
               (request {:method :get :url "not a url" :query-params {:a 1}}))))

(defn- ssl-context-with
  "SSLContext returning `socket-factory`, to check a client uses it."
  ^SSLContext [socket-factory]
  (proxy [SSLContext] [(proxy [SSLContextSpi] []
                         (engineGetSocketFactory [] socket-factory))
                       nil
                       "TLS"]))

(deftest test-tls-ssl-context
  (let [sf (.getSocketFactory (SSLContext/getDefault))
        tm (tls/trust-manager "test/resources/ca.pem")
        custom-tm-client ^OkHttpClient (client/client {:tls {:ssl-context (ssl-context-with sf)
                                                          :trust-manager tm}})
        default-tm-client ^OkHttpClient (client/client {:tls {:ssl-context (ssl-context-with sf)}})]
    (is (identical? sf (.sslSocketFactory custom-tm-client)))
    (is (identical? tm (.x509TrustManager custom-tm-client))
        "uses the given trust manager")
    (is (identical? sf (.sslSocketFactory default-tm-client)))
    (is (instance? X509TrustManager (.x509TrustManager default-tm-client))
        "without :trust-manager, uses the default trust manager")))

(defn- temp-file
  "Temporary file containing `content`."
  ^File [content]
  (doto (File/createTempFile "ok-http" ".pem")
    (.deleteOnExit)
    (spit content)))

(defn- subjects
  [certs]
  (map #(.getName (.getSubjectX500Principal ^java.security.cert.X509Certificate %)) certs))

(deftest test-tls-trust-manager
  (is (= ["CN=ok-http test CA" "CN=ok-http test client"]
         (subjects (.getAcceptedIssuers
                    (tls/trust-manager (temp-file (str (slurp "test/resources/ca.pem")
                                                       (slurp "test/resources/client.pem")))))))
      "every certificate of a CA bundle is trusted")
  (is (thrown-with-msg? clojure.lang.ExceptionInfo #"no certificate"
                        (tls/trust-manager (temp-file "")))))

(deftest test-tls-key-manager
  (doseq [[key cert algorithm] [["test/resources/client.key" "test/resources/client.pem" "RSA"]
                                ["test/resources/client-ec.key" "test/resources/client-ec.pem" "EC"]]]
    (let [km (tls/key-manager key cert)
          [alias] (.getClientAliases km algorithm nil)]
      (is (= algorithm (.getAlgorithm (.getPrivateKey km alias))))
      (is (= (subjects (map identity (.getCertificateChain km alias)))
             (subjects (with-open [in (clojure.java.io/input-stream cert)]
                         (.generateCertificates (java.security.cert.CertificateFactory/getInstance "X.509") in)))))))
  (doseq [pem ["-----BEGIN RSA PRIVATE KEY-----\nAAAA\n-----END RSA PRIVATE KEY-----\n"
               "-----BEGIN ENCRYPTED PRIVATE KEY-----\nAAAA\n-----END ENCRYPTED PRIVATE KEY-----\n"]]
    (is (thrown-with-msg? clojure.lang.ExceptionInfo #"unencrypted PKCS#8"
                          (tls/key-manager (temp-file pem) "test/resources/client.pem")))))

(deftest test-tls-eddsa-key
  (let [k (.getPrivate (.generateKeyPair (java.security.KeyPairGenerator/getInstance "Ed25519")))
        pem (temp-file (str "-----BEGIN PRIVATE KEY-----\n"
                            (.encodeToString (java.util.Base64/getMimeEncoder) (.getEncoded k))
                            "\n-----END PRIVATE KEY-----\n"))]
    (is (= "EdDSA" (.getAlgorithm ^java.security.PrivateKey (#'tls/private-key pem))))))

(deftest test-tls-invalid
  (is (thrown-with-msg? clojure.lang.ExceptionInfo #"Invalid :tls options"
                        (client/client {:tls {:ssl-context (SSLContext/getDefault)
                                              :ca "test/resources/ca.pem"}})))
  (is (thrown-with-msg? clojure.lang.ExceptionInfo #"Invalid :tls options"
                        (client/client {:tls {:ca "test/resources/ca.pem"
                                              :trust-manager (tls/trust-manager "test/resources/ca.pem")}})))
  (is (thrown-with-msg? clojure.lang.ExceptionInfo #"Invalid :tls options"
                        (client/client {:tls {:key "test/resources/client.key"}}))
      ":key requires :cert"))

(defn- trusted-issuers
  [^OkHttpClient c]
  (map #(.getName (.getSubjectX500Principal ^java.security.cert.X509Certificate %))
       (.getAcceptedIssuers (.x509TrustManager c))))

(deftest test-tls-pem-files
  (is (= ["CN=ok-http test CA"]
         (trusted-issuers (client/client {:tls {:ca "test/resources/ca.pem"}})))
      ":ca alone trusts only that CA")
  (is (= ["CN=ok-http test CA"]
         (trusted-issuers (client/client {:tls {:ca "test/resources/ca.pem"
                                                :cert "test/resources/client.pem"
                                                :key "test/resources/client.key"}}))))
  (is (< 1 (count (trusted-issuers (client/client {:tls {:cert "test/resources/client.pem"
                                                         :key "test/resources/client.key"}}))))
      "without :ca, the JVM's default CAs are trusted"))

(deftest test-ssl-socket-factory
  (let [sf (.getSocketFactory (SSLContext/getDefault))
        tm (tls/trust-manager "test/resources/ca.pem")
        c ^OkHttpClient (client/client {:ssl-socket-factory [sf tm]})]
    (is (identical? sf (.sslSocketFactory c)))
    (is (identical? tm (.x509TrustManager c)))))

(deftest test-post-body
  (mocks/with-server 1234 (fn [{:keys [body]}] {:status 200 :body body})
    (let [{:keys [status body]}
          (request {:method :post
                    :url "http://localhost:1234"
                    :body "abc"
                    :response-body-decoder :string})]
      (is (= 200 status))
      (is (= "abc" body)))

    (let [{:keys [status body]}
          (request {:method :post
                    :url "http://localhost:1234"
                    :response-body-decoder :string})]
      (is (= 200 status))
      (is (= "" body)))

    (let [{:keys [status body]}
          (request {:method :post
                    :url "http://localhost:1234"
                    :response-body-decoder :byte-stream})]
      (is (= 200 status))
      (is (= "" (slurp body))))))

(deftest test-post-file-input-stream-body
  (mocks/with-server 1234 (fn [{:keys [body]}] {:status 200 :body body})
    (let [f (doto (File/createTempFile "ok-http" ".txt")
              (.deleteOnExit)
              (spit "from file"))
          fis (FileInputStream. f)
          {:keys [status body]} (request {:method :post
                                          :url "http://localhost:1234"
                                          :body fis
                                          :response-body-decoder :string})]
      (is (= 200 status))
      (is (= "from file" body))
      (is (thrown? IOException (.read fis))
          "request body stream is closed once sent"))))

;; #_(deftest test-post-form-params
;;     (mocks/with-server 1234 (fn [{:keys [body]}] {:status 200 :body body})
;;       (let [{:keys [status body]}
;;             (request {:method :post
;;                       :url "http://localhost:1234"}
;;                      :response-body-decoder :string)]
;;         (is (= 200 status))
;;         (is (= "a=1" body)))

;;       (let [{:keys [status body]}
;;             (request {:method :post
;;                       :url "http://localhost:1234"
;;                       :s-exp.ok-http.response/body-handler :string
;;                       :form-params {}})]
;;         (is (= 200 status))
;;         (is (= "" body)))))

#_(deftest test-post-form-params+body
    (mocks/with-server 1234 (fn [{:keys [body]}] {:status 200 :body body})
      (let [{:keys [status body]}
            (request {:method :post
                      :url "http://localhost:1234"
                      :s-exp.ok-http.response/body-handler :string
                      :form-params {:a 1}
                      :body "a"})]
        (is (= 200 status))
        (is (= "a" body) "body always takes over if specified"))

      (let [{:keys [status body]}
            (request {:method :post
                      :url "http://localhost:1234"
                      :s-exp.ok-http.response/body-handler :string
                      :form-params {}
                      :body "a"})]
        (is (= 200 status))
        (is (= "a" body)))))

(deftest test-error-handling
  (mocks/with-server 1234 (constantly {:status 400
                                       :body "Invalid"})
    (let [e (try
              (request {:method :get
                        :url "http://localhost:1234"
                        :response-body-decoder :string})
              nil
              (catch clojure.lang.ExceptionInfo e e))
          {:keys [status body]} (:response (ex-data e))]
      (is (some? e) "4xx response throws")
      (is (= 400 status))
      (is (= "Invalid" body)))))

(defn- error-body
  [req]
  (try
    (request req)
    nil
    (catch clojure.lang.ExceptionInfo e
      (-> e ex-data :response :body))))

(deftest test-success-statuses
  (doseq [status [208 226]]
    (mocks/with-server 1234 (constantly {:status status :body "ok"})
      (is (= status (:status (request {:method :get :url "http://localhost:1234"})))
          (str status " is a success status")))))

(defn- with-cache-client
  "Calls `f` with a client caching in a fresh temporary directory, then shuts
  the client down and deletes the directory."
  [f]
  (let [dir (.toFile (Files/createTempDirectory "ok-http-cache" (make-array FileAttribute 0)))
        c (client/client {:cache {:directory dir :max-size (* 10 1024 1024)}})]
    (try
      (f c)
      (finally
        (client/shutdown! c)
        ;; children before parents
        (run! #(.delete ^File %) (reverse (file-seq dir)))))))

(deftest test-cache
  (let [hits (atom 0)]
    (mocks/with-server 1234 (fn [_]
                              {:status 200
                               :headers {"Cache-Control" "max-age=60"}
                               :body (str "hit " (swap! hits inc))})
      (with-cache-client
        (fn [c]
          (let [req {:method :get :url "http://localhost:1234"}]
            (is (= "hit 1" (:body (client/request c req))))
            (is (= "hit 1" (:body (client/request c req))) "served from cache")
            (is (= 1 @hits))

            (is (= "hit 2" (:body (client/request c (assoc req :cache-control :force-network)))))
            (is (= 2 @hits) ":force-network skips the cache")

            (is (= "hit 2" (:body (client/request c (assoc req :cache-control :force-cache)))))
            (is (= 504 (:status (client/request c {:method :get
                                                   :url "http://localhost:1234/uncached"
                                                   :cache-control :force-cache
                                                   :throw-on-error false})))
                ":force-cache never hits the network")
            (is (= 2 @hits))

            (is (= "hit 3" (:body (client/request c (assoc req :cache-control CacheControl/FORCE_NETWORK)))))))))))

(deftest test-cache-status
  (let [hits (atom 0)]
    (mocks/with-server 1234 (fn [{:keys [uri headers]}]
                              (swap! hits inc)
                              (case uri
                                "/fresh" {:status 200
                                          :headers {"Cache-Control" "max-age=60"}
                                          :body "fresh"}
                                "/etag" (if (= "\"v1\"" (get headers "if-none-match"))
                                          {:status 304 :headers {"ETag" "\"v1\""} :body ""}
                                          {:status 200
                                           :headers {"ETag" "\"v1\"" "Cache-Control" "no-cache"}
                                           :body "etag"})))
      (with-cache-client
        (fn [c]
          (let [status (fn [req] (:cache-status (client/request c (merge {:method :get :throw-on-error false} req))))]
            (is (= :miss (status {:url "http://localhost:1234/fresh"})))
            (is (= :hit (status {:url "http://localhost:1234/fresh"})))
            (is (= :miss (status {:url "http://localhost:1234/fresh" :cache-control :force-network})))

            (is (= :miss (status {:url "http://localhost:1234/etag"})))
            (let [{:keys [body cache-status]} (client/request c {:method :get :url "http://localhost:1234/etag"})]
              (is (= :conditional-hit cache-status) "revalidated with a 304")
              (is (= "etag" body) "body comes from the cache"))

            (is (= :miss (status {:url "http://localhost:1234/uncached" :cache-control :force-cache}))))))

      (is (= :miss (:cache-status (request {:method :get :url "http://localhost:1234/fresh"})))
          "clients without a cache always miss"))))

(deftest test-invalid-cache-options
  (is (thrown-with-msg? clojure.lang.ExceptionInfo #"Invalid cache options"
                        (client/client {:cache {:directory "/tmp/ok-http-unused"}})))
  (is (thrown-with-msg? clojure.lang.ExceptionInfo #"Invalid cache options"
                        (client/client {:cache {:max-size 1024}}))))

(deftest test-invalid-multipart-part
  (is (thrown-with-msg? clojure.lang.ExceptionInfo #"Invalid multipart part"
                        (request {:method :post
                                  :url "http://localhost:1234"
                                  :multipart [{:name "a" :content nil}]})))
  (is (thrown-with-msg? clojure.lang.ExceptionInfo #"Invalid multipart part"
                        (request {:method :post
                                  :url "http://localhost:1234"
                                  :multipart [{:content "x"}]}))))

(deftest test-unknown-cache-control
  (is (thrown-with-msg? clojure.lang.ExceptionInfo #"Unknown cache control"
                        (request {:method :get
                                  :url "http://localhost:1234"
                                  :cache-control :force-everything}))))

(deftest test-max-error-body-size
  (let [large (apply str (repeat (* 2 1024 1024) "x"))]
    (mocks/with-server 1234 (constantly {:status 500 :body large})
      (is (= (* 1024 1024)
             (count (error-body {:method :get :url "http://localhost:1234"})))
          "error bodies are capped at 1MB by default")
      (is (= "xxxxxxxxxx"
             (error-body {:method :get
                          :url "http://localhost:1234"
                          :max-error-body-size 10}))
          "cap is configurable")
      (is (= "xxxxxxxxxx"
             (slurp (error-body {:method :get
                                 :url "http://localhost:1234"
                                 :max-error-body-size 10
                                 :response-body-decoder :byte-stream})))
          "cap applies to every decoder")
      (is (= (count large)
             (count (:body (request {:method :get
                                     :url "http://localhost:1234"
                                     :throw-on-error false}))))
          "non-throwing responses are not capped"))))

(deftest test-response-body-read-timeout
  ;; head is larger than jetty's output buffer so headers are flushed
  ;; before the stream stalls
  (let [handler (fn [_] {:status 200 :body (slow-stream (* 64 1024) 1000)})]
    (mocks/with-server 1234 handler
      (is (thrown? IOException
                   (request {:read-timeout 100}
                            {:method :get
                             :url "http://localhost:1234"
                             :response-body-decoder :string}))
          "when we try to realize we will get the actual exception")
      (let [{:keys [body]} (request {:read-timeout 100}
                                    {:method :get
                                     :url "http://localhost:1234"
                                     :response-body-decoder :byte-stream})]
        (is (thrown? IOException (slurp body))
            "byte-stream body throws when read after the timeout"))
      (is (seq (slurp (:body (request {:read-timeout 3000}
                                      {:method :get
                                       :url "http://localhost:1234"
                                       :response-body-decoder :byte-stream}))))
          "we got content before timeout"))))

(deftest client-shutdown
  (is (client/shutdown! (client/client))))
