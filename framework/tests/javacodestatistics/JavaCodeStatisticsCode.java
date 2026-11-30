import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

// JavaCodeStatistics issues no diagnostics.  JavaCodeStatisticsTest checks the statistics that it
// prints.  Each comment states how much a construct adds to the counts.
public class JavaCodeStatisticsCode<T> { // 1 generic

  @SuppressWarnings({"unchecked", "index:array.access.unsafe.high"}) // 1 suppression
  List<String> m(Object o, int[] a) { // 1 generic
    a[0] = 1; // 1 array access
    return (List<String>) o; // 1 generic, 1 typecast
  }

  List<Integer> makeList() { // 1 generic
    return new ArrayList<>(); // 1 generic
  }

  <U> List<U> emptyList() { // 2 generics
    return Collections.<U>emptyList(); // 1 generic
  }

  int[][] makeArray(int n) {
    assert n >= 0 : "@AssumeAssertion(index): n is a length"; // 1 suppression
    return new int[n][n]; // 2 array creation dimensions
  }
}
