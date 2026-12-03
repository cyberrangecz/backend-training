package cz.cyberrange.platform.training.service.unit.utils;

import static org.junit.jupiter.api.Assertions.assertEquals;

import cz.cyberrange.platform.training.service.utils.CsvLine;
import org.junit.jupiter.api.Test;

public class CsvLineTest {

  @Test
  public void neutralisesEveryFormulaTrigger() {
    assertEquals("'=1+1\n", CsvLine.of("=1+1"));
    assertEquals("'+1\n", CsvLine.of("+1"));
    assertEquals("'-1\n", CsvLine.of("-1"));
    assertEquals("'@SUM(1)\n", CsvLine.of("@SUM(1)"));
    assertEquals("'\tcell\n", CsvLine.of("\tcell"));
    assertEquals("\"'\rcell\"\n", CsvLine.of("\rcell"));
  }

  @Test
  public void quotesCellsHoldingDelimitersQuotesOrLineBreaks() {
    assertEquals("\"a,b\",\"say \"\"hi\"\"\",\"x\ny\"\n", CsvLine.of("a,b", "say \"hi\"", "x\ny"));
  }

  @Test
  public void keepsPlainTextAndNumbersAndWritesNullAsEmpty() {
    assertEquals("plain,-5,,3\n", CsvLine.of("plain", -5, null, 3L));
  }

  @Test
  public void neutralisesFormulaThatNeedsQuotingToo() {
    assertEquals(
        "\"'=HYPERLINK(\"\"http://x\"\",\"\"y\"\")\"\n",
        CsvLine.of("=HYPERLINK(\"http://x\",\"y\")"));
  }

  @Test
  public void neutralisesNumericTextButNotNumbers() {
    assertEquals("'-5,-5\n", CsvLine.of("-5", -5));
  }

  @Test
  public void keepsEmptyTextEmptyAndNeutralisesLoneTrigger() {
    assertEquals("'=,,\"'\t\"\n", CsvLine.of("=", "", "\t"));
  }

  @Test
  public void writesNonNumberObjectsThroughStringValue() {
    assertEquals(
        "true,2026-12-02T10:15\n",
        CsvLine.of(true, java.time.LocalDateTime.of(2026, 12, 2, 10, 15)));
  }

  @Test
  public void writesOnlyLineFeedWithoutCells() {
    assertEquals("\n", CsvLine.of());
  }
}
