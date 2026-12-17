// javac inserts a call to `java.lang.Record`'s constructor in each canonical constructor of a
// record.  The annotated JDK declares that constructor `@SideEffectFree`, so the inserted call is
// permitted in a constructor that is annotated `@SideEffectsOnly` or `@SideEffectFree`.

// @below-java17-jdk-skip-test

import java.util.ArrayList;
import java.util.List;
import org.checkerframework.dataflow.qual.SideEffectFree;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

public class RecordConstructorSeonly {

  static List<Integer> log = new ArrayList<>();

  record Compact(int x) {
    @SideEffectsOnly("this")
    Compact {}
  }

  record Canonical(int x) {
    @SideEffectsOnly("this")
    Canonical(int x) {
      this.x = x;
    }
  }

  record Delegating(int x) {
    @SideEffectsOnly("this")
    Delegating {}

    @SideEffectsOnly("this")
    Delegating() {
      this(0);
    }
  }

  record SideEffectFreeCompact(int x) {
    @SideEffectFree
    SideEffectFreeCompact {}
  }

  record SideEffectFreeCanonical(int x) {
    @SideEffectFree
    SideEffectFreeCanonical(int x) {
      this.x = x;
    }
  }

  // The rest of a record constructor is checked.

  record CompactModifiesLog(int x) {
    @SideEffectsOnly("this")
    CompactModifiesLog {
      // :: error: (purity.incorrect.sideeffectsonly)
      log.add(x);
    }
  }

  record CompactPermitsLog(int x) {
    @SideEffectsOnly("RecordConstructorSeonly.log")
    CompactPermitsLog {
      log.add(x);
    }
  }

  record SideEffectFreeModifiesLog(int x) {
    @SideEffectFree
    SideEffectFreeModifiesLog {
      // :: error: (purity.call)
      log.add(x);
    }
  }
}
