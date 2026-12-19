// Tests for cases where a finally block discards a resource collection that a `return` statement in
// the try block returns.  The discarded collection never reaches the caller, so the method must
// fulfill the obligations of the collection's elements.

import java.util.ArrayList;
import java.util.List;
import org.checkerframework.checker.collectionownership.qual.*;
import org.checkerframework.checker.mustcall.qual.*;

class FinallyReplacesCollectionReturn {

  static @OwningCollection List<Resource> notReplaced() {
    List<Resource> list = new ArrayList<>();
    list.add(new Resource());
    try {
      return list;
    } finally {
    }
  }

  static @OwningCollection List<Resource> replaced() {
    List<Resource> list = new ArrayList<>();
    // :: error: unfulfilled.collection.obligations
    list.add(new Resource());
    try {
      return list;
    } finally {
      return new ArrayList<Resource>();
    }
  }

  // @NotOwning makes the return transfer only the obligations of the elements.
  static @NotOwning @OwningCollection List<Resource> replacedNotOwning() {
    List<Resource> list = new ArrayList<>();
    // :: error: unfulfilled.collection.obligations
    list.add(new Resource());
    try {
      return list;
    } finally {
      return new ArrayList<Resource>();
    }
  }
}
