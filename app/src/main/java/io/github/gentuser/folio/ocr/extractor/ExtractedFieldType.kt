package io.github.gentuser.folio.ocr.extractor

/**
 * Tipo di dato strutturato estratto dal testo OCR. L'ordine di
 * dichiarazione segue la priorita' di ordinamento dei risultati
 * (vedi `OcrFieldExtractor`): importi, IBAN, codici fiscali e
 * previdenziali, date, numeri di fattura, contatti.
 */
enum class ExtractedFieldType {
    // Universali
    AMOUNT,
    DATE,
    IBAN,
    BIC,
    EMAIL,
    PHONE,
    INVOICE_NUMBER,

    // Italia
    IT_TAX_CODE,
    IT_VAT,
    IT_HEALTH_CARD,

    // Francia
    FR_NIR,
    FR_SIREN,
    FR_SIRET,
    FR_SPI,

    // Spagna
    ES_DNI,
    ES_NIE,
    ES_NIF_CIF,
    ES_NUSS,

    // Portogallo
    PT_NIF,
    PT_NISS,
    PT_CC,

    // Regno Unito / Stati Uniti
    UK_NINO,
    UK_UTR,
    US_SSN,
    US_EIN,

    // Germania
    DE_STEUER_ID,
    DE_RV_NUMBER
}
