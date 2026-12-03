package cz.cyberrange.platform.training.service.utils;

import java.util.Arrays;
import org.apache.commons.csv.CSVFormat;

/**
 * Builds CSV lines whose cells are safe to open in a spreadsheet. Quoting is done by Apache Commons
 * CSV; a text cell that a spreadsheet would read as a formula gets a neutralising prefix first.
 */
public final class CsvLine {
  private static final String FORMULA_TRIGGERS = "=+-@\t\r";
  private static final String NEUTRALISING_PREFIX = "'";
  private static final String LINE_FEED = "\n";
  private static final CSVFormat FORMAT = CSVFormat.DEFAULT;

  private CsvLine() {}

  /**
   * Joins the cells into one comma-separated line ending in a line feed. A null cell becomes an
   * empty one. Numbers are written as they are; any other value that starts with a formula trigger
   * gets a leading single quote.
   *
   * @param cells the cell values, rendered through {@link String#valueOf(Object)}
   * @return the CSV line
   */
  public static String of(Object... cells) {
    return FORMAT.format(Arrays.stream(cells).map(CsvLine::neutralised).toArray()) + LINE_FEED;
  }

  private static Object neutralised(Object cell) {
    if (cell == null || cell instanceof Number) {
      return cell;
    }
    String text = String.valueOf(cell);
    return !text.isEmpty() && FORMULA_TRIGGERS.indexOf(text.charAt(0)) >= 0
        ? NEUTRALISING_PREFIX + text
        : text;
  }
}
