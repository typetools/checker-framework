import java.util.Iterator;
import java.util.List;

// The iterator() method of an Iterable can return a type variable.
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

  // The element type, List<T>, contains the type parameter.
  abstract static class Rows<T> implements Iterable<List<T>> {}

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

  // The element type contains the capture of the wildcard, below its top level.
  void rowsWildcard(Rows<?> rows) {
    for (List<?> row : rows) {
      row.size();
    }
  }

  // The upper bound of T has a wildcard type argument that is not captured.
  <T extends Rows<?>> void rowsWildcardBound(T rows) {
    for (List<?> row : rows) {
      row.size();
    }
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

  // The element type is `Integer`, the type argument of `List<Integer>`, so the loop unboxes and
  // widens each element.
  long integerList(List<Integer> list) {
    long sum = 0;
    for (long x : list) {
      sum += x;
    }
    return sum;
  }

  // The element type is the capture of `? extends Integer`.
  long integerWildcardList(List<? extends Integer> list) {
    long sum = 0;
    for (int x : list) {
      sum += x;
    }
    for (long x : list) {
      sum += x;
    }
    return sum;
  }
}
