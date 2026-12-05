import java.util.List;
import java.util.Queue;
import org.checkerframework.checker.mustcall.qual.MustCallUnknown;

class WildcardElementAccess {

  // A plain Object has no must-call methods.
  static Object first(List<? extends @MustCallUnknown Object> l) {
    // :: error: return
    return l.get(0);
  }

  static @MustCallUnknown Object firstUnknown(List<? extends @MustCallUnknown Object> l) {
    return l.get(0);
  }

  static String describe(List<? extends @MustCallUnknown Object> l) {
    return l.get(0).toString();
  }

  static void poll(Queue<? extends @MustCallUnknown Object> q) {
    // :: error: required.method.not.known
    q.poll();
  }
}
