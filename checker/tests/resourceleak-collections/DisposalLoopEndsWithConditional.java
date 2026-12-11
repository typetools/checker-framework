// A disposal loop whose body ends with a conditional, both of whose branches continue the loop,
// disposes of an element only if both branches call the required methods on it.

import java.util.List;
import org.checkerframework.checker.calledmethods.qual.*;
import org.checkerframework.checker.collectionownership.qual.*;

class DisposalLoopEndsWithConditional {

  @EnsuresCalledMethodsIf(expression = "#1", methods = "close", result = true)
  static boolean tryClose(Resource r) {
    r.close();
    return true;
  }

  // :: error: unfulfilled.collection.obligations
  void closeOnOneBranch(@OwningCollection List<Resource> list) {
    for (Resource r : list) {
      r.flush();
      if (tryClose(r)) {
        continue;
      }
    }
  }

  void closeOnBothBranches(@OwningCollection List<Resource> list) {
    for (Resource r : list) {
      r.flush();
      if (tryClose(r)) {
        continue;
      }
      r.close();
    }
  }
}
