package example; final class Revision { static String render(String value) { return java.text.Normalizer.normalize(value, java.text.Normalizer.Form.NFC); } }
