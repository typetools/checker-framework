// The element type of an enhanced `for` loop over a multi-catch parameter is a supertype of the
// element type of every alternative, not just of the first one.

import java.util.List;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;

@SuppressWarnings("serial")
public abstract class EnhancedForMultiCatchElement {
  abstract static class NonNullElements extends Exception implements Iterable<@NonNull String> {}

  abstract static class NullableElements extends Exception implements Iterable<@Nullable String> {}

  abstract void mayThrow() throws NonNullElements, NullableElements;

  void nonNullFirst() {
    try {
      mayThrow();
    } catch (NonNullElements | NullableElements e) {
      // :: error: [enhancedfor]
      for (@NonNull String s : e) {}
    }
  }

  void nullableFirst() {
    try {
      mayThrow();
    } catch (NullableElements | NonNullElements e) {
      // :: error: [enhancedfor]
      for (@NonNull String s : e) {}
    }
  }

  void nullableVariable() {
    try {
      mayThrow();
    } catch (NonNullElements | NullableElements e) {
      for (@Nullable String s : e) {}
    }
  }

  abstract static class MoreNonNullElements extends Exception
      implements Iterable<@NonNull String> {}

  abstract void mayThrowNonNull() throws NonNullElements, MoreNonNullElements;

  void allNonNull() {
    try {
      mayThrowNonNull();
    } catch (NonNullElements | MoreNonNullElements e) {
      for (@NonNull String s : e) {}
    }
  }

  // The least upper bound of `List<@NonNull String>` and `List<@Nullable String>` is
  // `List<@Nullable String>`, which is not a supertype of `List<@NonNull String>`.

  abstract static class NonNullLists extends Exception implements Iterable<List<@NonNull String>> {}

  abstract static class NullableLists extends Exception
      implements Iterable<List<@Nullable String>> {}

  abstract static class MoreNonNullLists extends Exception
      implements Iterable<List<@NonNull String>> {}

  abstract void mayThrowLists() throws NonNullLists, NullableLists, MoreNonNullLists;

  void invariantNullableVariable() throws MoreNonNullLists {
    try {
      mayThrowLists();
    } catch (NonNullLists | NullableLists e) {
      // :: error: [enhancedfor]
      for (List<@Nullable String> xs : e) {
        xs.add(null);
      }
    }
  }

  void invariantNullableVariableNullableFirst() throws MoreNonNullLists {
    try {
      mayThrowLists();
    } catch (NullableLists | NonNullLists e) {
      // :: error: [enhancedfor]
      for (List<@Nullable String> xs : e) {
        xs.add(null);
      }
    }
  }

  void invariantNonNullVariable() throws MoreNonNullLists {
    try {
      mayThrowLists();
    } catch (NonNullLists | NullableLists e) {
      // :: error: [enhancedfor]
      for (List<@NonNull String> xs : e) {}
    }
  }

  void invariantSameTypeArgument() throws NullableLists {
    try {
      mayThrowLists();
    } catch (NonNullLists | MoreNonNullLists e) {
      for (List<@NonNull String> xs : e) {
        xs.add("");
      }
    }
  }
}
