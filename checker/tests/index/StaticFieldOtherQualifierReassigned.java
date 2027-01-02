import java.util.Arrays;
import org.checkerframework.checker.index.qual.SearchIndexFor;

// A static field has one value, whatever the qualifier through which code accesses it, so an
// assignment through one qualifier discards what the store records about the field, even if the
// store cannot represent the type of the assigned value.  Here, that type names the assigned field.
//
// The Search Index Checker issues each expected [assignment] error.  The test `B.i < a.length`
// prevents the Upper Bound Checker from issuing an error on the same line.
public class StaticFieldOtherQualifierReassigned {

  static class Base {
    static int i;
  }

  static class A extends Base {}

  static class B extends Base {}

  void readAssignedQualifier(int[] a, int[][] bb, @SearchIndexFor("#2[B.i]") int j) {
    // :: error: [reassignment.invalidates.type]
    A.i = Arrays.binarySearch(a, 3);
    // :: error: [reassignment.invalidates.type]
    B.i = j;
    if (B.i < a.length) {
      // :: error: [assignment]
      @SearchIndexFor("a") int z = B.i;
    }
  }

  void readOtherQualifier(int[] a, int[][] bb, @SearchIndexFor("#2[B.i]") int j) {
    // :: error: [reassignment.invalidates.type]
    A.i = Arrays.binarySearch(a, 3);
    // :: error: [reassignment.invalidates.type]
    B.i = j;
    if (B.i < a.length) {
      // :: error: [assignment]
      @SearchIndexFor("a") int z = A.i;
    }
  }

  void notReassigned(int[] a) {
    A.i = Arrays.binarySearch(a, 3);
    @SearchIndexFor("a") int z = B.i;
  }
}
