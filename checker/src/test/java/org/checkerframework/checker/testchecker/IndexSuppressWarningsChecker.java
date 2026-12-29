package org.checkerframework.checker.testchecker;

import java.util.HashMap;
import java.util.Map;
import org.checkerframework.checker.index.IndexChecker;

/**
 * An Index Checker that supplies a value for the {@code suppressWarnings} option by overriding
 * {@link #getOptions}, as the manual describes.
 */
public class IndexSuppressWarningsChecker extends IndexChecker {

  /** Creates an IndexSuppressWarningsChecker. */
  public IndexSuppressWarningsChecker() {}

  @Override
  public Map<String, String> getOptions() {
    Map<String, String> options = new HashMap<>(super.getOptions());
    options.put("suppressWarnings", "from.greater.than.to");
    return options;
  }
}
