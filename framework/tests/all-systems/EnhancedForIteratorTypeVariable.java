import java.util.Iterator;

// The iterator() method of an Iterable may return a type variable.
public class EnhancedForIteratorTypeVariable {
  abstract static class StringIterable<I extends Iterator<String>> implements Iterable<String> {
    @SuppressWarnings({
      "unneeded.suppression", // nonempty only issues an error when run alone.
      "nonempty:override.return" // Iterable.iterator() returns @PolyNonEmpty.
    })
    @Override
    public abstract I iterator();
  }

  abstract static class IntegerIterable<I extends Iterator<Integer>> implements Iterable<Integer> {
    @SuppressWarnings({
      "unneeded.suppression", // nonempty only issues an error when run alone.
      "nonempty:override.return" // Iterable.iterator() returns @PolyNonEmpty.
    })
    @Override
    public abstract I iterator();
  }

  <I extends Iterator<String>> void strings(StringIterable<I> iterable) {
    for (String s : iterable) {}
  }

  void stringsWildcard(StringIterable<?> iterable) {
    for (String s : iterable) {}
  }

  // The upper bound of T has a wildcard type argument that is not captured.
  <T extends StringIterable<?>> void stringsWildcardBound(T iterable) {
    for (String s : iterable) {}
  }

  <I extends Iterator<Integer>> long integers(IntegerIterable<I> iterable) {
    long sum = 0;
    for (int x : iterable) {
      sum += x;
    }
    for (long x : iterable) {
      sum += x;
    }
    return sum;
  }
}
