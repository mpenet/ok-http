(ns s-exp.ok-http.tls
  "Builds TLS contexts, trust managers and key managers, from PEM files or an
  existing SSLContext."
  (:require [clojure.java.io :as io])
  (:import (java.security KeyFactory KeyStore PrivateKey)
           (java.security.cert Certificate CertificateFactory)
           (java.security.spec InvalidKeySpecException PKCS8EncodedKeySpec)
           (java.util Base64)
           (javax.net.ssl KeyManager
                          KeyManagerFactory
                          SSLContext
                          TrustManager
                          TrustManagerFactory
                          X509KeyManager
                          X509TrustManager)))

(set! *warn-on-reflection* true)

(defn- certificates
  "X.509 certificates of a PEM file."
  [file]
  (with-open [in (io/input-stream file)]
    (vec (.generateCertificates (CertificateFactory/getInstance "X.509") in))))

(def ^:private key-algorithms ["RSA" "EC" "EdDSA"])

(defn- private-key
  "Private key of an unencrypted PKCS#8 PEM file."
  ^PrivateKey [file]
  (let [[_ base64] (re-find #"(?s)-----BEGIN PRIVATE KEY-----(.+?)-----END PRIVATE KEY-----"
                            (slurp file))
        spec (when base64
               (PKCS8EncodedKeySpec. (.decode (Base64/getMimeDecoder) ^String base64)))]
    (or (some (fn [algorithm]
                (try
                  (.generatePrivate (KeyFactory/getInstance algorithm) spec)
                  (catch InvalidKeySpecException _ nil)))
              (when spec key-algorithms))
        (throw (ex-info "Invalid :key, expected an unencrypted PKCS#8 PEM key (-----BEGIN PRIVATE KEY-----) using RSA, EC (named curve) or EdDSA"
                        {:type :exoscale.ex/incorrect
                         :key (str file)})))))

(defn- x509-trust-manager
  ^X509TrustManager [^KeyStore key-store]
  (let [tmf (doto (TrustManagerFactory/getInstance (TrustManagerFactory/getDefaultAlgorithm))
              (.init key-store))]
    (some #(when (instance? X509TrustManager %) %)
          (.getTrustManagers tmf))))

(defn default-trust-manager
  "The JVM's default trust manager."
  ^X509TrustManager []
  (x509-trust-manager nil))

(defn trust-manager
  "Trust manager trusting only the certificates of the PEM file `ca`."
  ^X509TrustManager [ca]
  (let [certs (certificates ca)
        key-store (doto (KeyStore/getInstance (KeyStore/getDefaultType))
                    (.load nil nil))]
    (when (empty? certs)
      (throw (ex-info "Invalid :ca, no certificate found"
                      {:type :exoscale.ex/incorrect
                       :ca (str ca)})))
    (doseq [[i cert] (map-indexed vector certs)]
      (.setCertificateEntry key-store (str "ca-" i) cert))
    (x509-trust-manager key-store)))

(defn key-manager
  "Key manager presenting the private key of the PEM file `key`, with the
  certificate chain of the PEM file `cert`."
  ^X509KeyManager [key cert]
  (let [;; only protects the in-memory key store
        password (.toCharArray (str (random-uuid)))
        key-store (doto (KeyStore/getInstance (KeyStore/getDefaultType))
                    (.load nil nil)
                    (.setKeyEntry "key"
                                  (private-key key)
                                  password
                                  ^"[Ljava.security.cert.Certificate;" (into-array Certificate (certificates cert))))
        kmf (doto (KeyManagerFactory/getInstance (KeyManagerFactory/getDefaultAlgorithm))
              (.init key-store password))]
    (some #(when (instance? X509KeyManager %) %)
          (.getKeyManagers kmf))))

(defn context
  "`[ssl-context trust-manager]` for `:tls` options: either an `:ssl-context`
  with an optional `:trust-manager`, or PEM files `:ca`, `:cert` + `:key`."
  [{:as tls :keys [ssl-context key cert ca] given-trust-manager :trust-manager}]
  (when (or (and ssl-context (or key cert ca))
            (and given-trust-manager (not ssl-context))
            (not= (some? key) (some? cert)))
    (throw (ex-info "Invalid :tls options, use either :ssl-context (with an optional :trust-manager), or :ca and/or :cert + :key"
                    {:type :exoscale.ex/incorrect
                     :tls tls})))
  (if ssl-context
    [ssl-context (or given-trust-manager (default-trust-manager))]
    ;; one trust manager for both the context and okhttp
    (let [tm (if ca
               (trust-manager ca)
               (default-trust-manager))
          km (when key
               (key-manager key cert))]
      [(doto (SSLContext/getInstance "TLS")
         (.init (when km (into-array KeyManager [km]))
                (into-array TrustManager [tm])
                nil))
       tm])))
