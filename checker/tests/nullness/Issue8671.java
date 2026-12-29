// Test case for https://github.com/typetools/checker-framework/issues/8671
// The Checker Framework used to crash on `keySet()` calls whose receiver is a type variable.

import java.util.Map;
import java.util.Set;
import org.checkerframework.checker.nullness.qual.KeyFor;

public class Issue8671 {
  <M extends Map<String, String>> void typeVariable(M map) {
    map.keySet();
  }

  <M extends Map<String, String>, N extends M> void nestedTypeVariable(N map) {
    map.keySet();
  }

  <M extends Map<String, String>> Set<@KeyFor("#1") String> keys(M map) {
    return map.keySet();
  }
}
