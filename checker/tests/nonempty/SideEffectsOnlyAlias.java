// A call to a `@SideEffectsOnly` method discards the refinement of every expression that might
// denote an object that the call modifies.

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.checkerframework.checker.nonempty.qual.NonEmpty;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

class SideEffectsOnlyAlias {

  @SideEffectsOnly("#1")
  static void clear(List<String> list) {
    list.clear();
  }

  @SafeVarargs
  @SideEffectsOnly("#1[0]")
  static void clearFirst(List<String>... lists) {
    lists[0].clear();
  }

  static void requireNonEmpty(@NonEmpty List<String> list) {}

  static void requireNonEmptySet(@NonEmpty Set<String> set) {}

  void argument(List<String> list) {
    if (!list.isEmpty()) {
      clear(list);
      // :: error: [argument]
      requireNonEmpty(list);
    }
  }

  void aliasOfArgument(List<String> list) {
    List<String> alias = list;
    if (!alias.isEmpty()) {
      clear(list);
      // :: error: [argument]
      requireNonEmpty(alias);
    }
  }

  void aliasOfVarargsElement(List<String> list) {
    List<String> alias = list;
    if (!alias.isEmpty()) {
      clearFirst(list);
      // :: error: [argument]
      requireNonEmpty(alias);
    }
    // `new ArrayList<String>()` has no representation as a JavaExpression.
    if (!alias.isEmpty()) {
      clearFirst(list, new ArrayList<String>());
      // :: error: [argument]
      requireNonEmpty(alias);
    }
  }

  // The types `List` and `Set` are unrelated, so `set` is treated as not being an alias of `list`.
  void notAnAlias(List<String> list, Set<String> set) {
    if (!set.isEmpty()) {
      clear(list);
      requireNonEmptySet(set);
    }
  }
}
