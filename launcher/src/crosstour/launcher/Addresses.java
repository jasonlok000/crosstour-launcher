package crosstour.launcher;
/** The only places this app contacts. */
final class Addresses {
  /** Tried in this order. Each serves launcher.json and launcher.apk. The second is a PC on the home network. */
  static final String[] UPDATE = {
      "https://github.com/jasonlok000/crosstour-launcher/releases/latest/download/",
      "http://10.0.0.52:8080/",
  };
  static final String REPORT = "http://10.0.0.52:8080/" + "report";
  /** Only while remote testing is on, and only encrypted messages. */
  static final String RELAY = "https:" + "//ntfy.sh/";
  /** Only test builds have a value here. The real one looks for the phone that gives this unit its Wi-Fi. */
  static final String CAR_TEST = null;
  private Addresses() { }
}
