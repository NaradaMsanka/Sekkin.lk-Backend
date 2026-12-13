package com.cosmetic.ecommerce.payzy;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

/** Published Custom Web fields. Signing and payment verification remain unconfirmed; do not submit yet. */
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record PayzyCheckoutRequest(
        String xTestMode, String xShopid, String xAmount, String xOrderId, String xResponseUrl,
        String xFirstName, String xLastName, String xCompany, String xAddress, String xCountry,
        String xState, String xCity, String xZip, String xPhone, String xEmail,
        String xShipToFirstName, String xShipToLastName, String xShipToCompany,
        String xShipToAddress, String xShipToCountry, String xShipToState, String xShipToCity,
        String xShipToZip, String xFreight, String xVersion, String xPlatform,
        String signedFieldNames, String signature) {}
