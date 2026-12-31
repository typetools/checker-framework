// Like UnattributedGetterSeonly.java, but the getters return statically imported fields.  This file
// is in a package because a class in the unnamed package cannot be imported.

package unattributedstaticimport;

import static unattributedstaticimport.ImportedOnDemand.*;
import static unattributedstaticimport.ImportedSlots.SLOT;
import static unattributedstaticimport.ImportedSlots.TABLE;

import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

public class UnattributedStaticImportSeonly {

  // The getter returns `ImportedSlots.SLOT`.
  @SideEffectsOnly({"#1.marker", "#1.items[#1.slot()]"})
  static void assignNullThenAssignImportedSlot(ImportingHolder h) {
    h.marker = null;
    h.items[h.slot()] = null;
  }

  @SideEffectsOnly({"ImportedSlots.class", "#1.items[#1.slot()]"})
  static void reassignThenAssignImportedSlot(ImportingHolder h) {
    ImportedSlots.SLOT = 1;
    // :: error: (purity.incorrect.sideeffectsonly)
    h.items[h.slot()] = null;
  }

  // The getter returns `ImportedOnDemand.DEMAND_SLOT`.
  @SideEffectsOnly({"#1.marker", "#1.items[#1.onDemandSlot()]"})
  static void assignNullThenAssignOnDemandSlot(ImportingHolder h) {
    h.marker = null;
    h.items[h.onDemandSlot()] = null;
  }

  @SideEffectsOnly({"ImportedOnDemand.class", "#1.items[#1.onDemandSlot()]"})
  static void reassignThenAssignOnDemandSlot(ImportingHolder h) {
    ImportedOnDemand.DEMAND_SLOT = 1;
    // :: error: (purity.incorrect.sideeffectsonly)
    h.items[h.onDemandSlot()] = null;
  }

  // The getter returns `ImportedSlots.TABLE.index`.
  @SideEffectsOnly({"#1.marker", "#1.items[#1.tableSlot()]"})
  static void assignNullThenAssignImportedChainSlot(ImportingHolder h) {
    h.marker = null;
    h.items[h.tableSlot()] = null;
  }

  @SideEffectsOnly({"ImportedSlots.class", "#1.items[#1.tableSlot()]"})
  static void reassignThenAssignImportedChainSlot(ImportingHolder h, ImportedTable t) {
    ImportedSlots.TABLE = t;
    // :: error: (purity.incorrect.sideeffectsonly)
    h.items[h.tableSlot()] = null;
  }

  // The getter returns `h.SLOT`, which shadows the imported field.
  @SideEffectsOnly({"ImportedSlots.class", "#1.items[#1.slot()]"})
  static void reassignImportedThenAssignShadowingSlot(ShadowingHolder h) {
    ImportedSlots.SLOT = 1;
    h.items[h.slot()] = null;
  }

  @SideEffectsOnly({"#1.SLOT", "#1.items[#1.slot()]"})
  static void reassignThenAssignShadowingSlot(ShadowingHolder h) {
    h.SLOT = 1;
    // :: error: (purity.incorrect.sideeffectsonly)
    h.items[h.slot()] = null;
  }

  // The getter returns `EnclosingHolder.SLOT`, which shadows the imported field.
  @SideEffectsOnly({"EnclosingHolder.class", "#1.items[#1.slot()]"})
  static void reassignThenAssignEnclosingSlot(EnclosingHolder.Nested h) {
    EnclosingHolder.SLOT = 1;
    // :: error: (purity.incorrect.sideeffectsonly)
    h.items[h.slot()] = null;
  }
}

final class ImportingHolder {
  Object marker;
  Object[] items;

  @Pure
  int slot() {
    return SLOT;
  }

  @Pure
  int onDemandSlot() {
    return DEMAND_SLOT;
  }

  @Pure
  int tableSlot() {
    return TABLE.index;
  }
}

final class ShadowingHolder {
  Object[] items;
  int SLOT;

  @Pure
  int slot() {
    return SLOT;
  }
}

class EnclosingHolder {
  static int SLOT = 0;

  static final class Nested {
    Object[] items;

    @Pure
    int slot() {
      return SLOT;
    }
  }
}

class ImportedSlots {
  static int SLOT = 0;
  static ImportedTable TABLE = new ImportedTable();
}

class ImportedOnDemand {
  static int DEMAND_SLOT = 0;
}

class ImportedTable {
  int index;
}
