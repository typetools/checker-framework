// A disposal loop in a `finally` block disposes of the collection on every path through the
// `try` block, including a `return`.

import java.util.ArrayList;
import java.util.List;
import org.checkerframework.checker.collectionownership.qual.*;

class DisposalLoopInFinally {

  void enhancedFor(@OwningCollection List<Resource> list, boolean b) {
    try {
      if (b) {
        return;
      }
      System.out.println();
    } finally {
      for (Resource r : list) {
        r.close();
        r.flush();
      }
    }
  }

  void indexedFor(@OwningCollection List<Resource> list, boolean b) {
    try {
      if (b) {
        return;
      }
      System.out.println();
    } finally {
      for (int i = 0; i < list.size(); i++) {
        list.get(i).close();
        list.get(i).flush();
      }
    }
  }

  // The loop body starts with a conditional statement whose then branch goes to the loop update.
  void indexedForBodyStartsWithConditional(
      @OwningCollection List<Resource> list, boolean b, boolean skip) {
    try {
      if (b) {
        return;
      }
      System.out.println();
    } finally {
      for (int i = 0; i < list.size(); i++) {
        if (skip) {
          list.get(i).flush();
          list.get(i).close();
          continue;
        }
        list.get(i).close();
        list.get(i).flush();
      }
    }
  }

  // The loop body starts with a conditional statement whose then branch is `continue`, so that
  // the then edge goes directly to the loop update.  The loop does not dispose of the elements
  // that it skips.  The copy of the `finally` block that only an ignored exception leads to is not
  // analyzed.
  void indexedForBodyStartsWithContinue(
      // :: error: unfulfilled.collection.obligations
      @OwningCollection List<Resource> list, boolean b, boolean skip) {
    try {
      if (b) {
        return;
      }
      System.out.println();
    } finally {
      for (int i = 0; i < list.size(); i++) {
        if (skip) {
          continue;
        }
        list.get(i).close();
        list.get(i).flush();
      }
    }
  }

  void local(boolean b) {
    List<Resource> list = new ArrayList<>();
    list.add(new Resource());
    try {
      if (b) {
        return;
      }
      System.out.println();
    } finally {
      for (Resource r : list) {
        r.close();
        r.flush();
      }
    }
  }
}
