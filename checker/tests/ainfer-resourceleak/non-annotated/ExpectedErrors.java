// This file contains expected warnings that remain after inference.

import java.util.List;
import org.checkerframework.checker.collectionownership.qual.*;
import org.checkerframework.checker.mustcall.qual.*;

class ExpectedErrors {

  @InheritableMustCall("close")
  static class Res {
    void close() {}
  }

  void notReassigned(@NotOwningCollection List<Res> list, @NotOwning Res res) {
    list.add(res);
  }

  // A reassigned @NotOwning parameter might hold an owning value, so inserting it into a
  // @NotOwningCollection is an error.  Without inference, a use of a parameter that is not @Owning
  // has no must-call methods, so only inference observes this.
  void reassigned(@NotOwningCollection List<Res> list, @NotOwning Res res) {
    res.close();
    res = new Res();
    // :: warning: [illegal.collection.mutator.owning.insert.into.notowning]
    list.add(res);
    res.close();
  }
}
