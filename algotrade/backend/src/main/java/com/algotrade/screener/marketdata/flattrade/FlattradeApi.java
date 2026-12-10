package com.algotrade.screener.marketdata.flattrade;

import java.util.Map;

/** Thin seam over the Flattrade REST API so the provider can be tested without a broker session. */
public interface FlattradeApi {

    /**
     * POSTs {@code jData=<fields as json, with uid added>&jKey=<session token>} to
     * {@code <baseUrl>/<endpoint>} and returns the raw response body.
     *
     * @throws IllegalStateException if there is no session, the call fails, or the session expired
     */
    String post(String endpoint, Map<String, Object> fields);
}
