/*
 * Logisim-evolution - digital logic design tool and simulator
 * Copyright by the Logisim-evolution developers
 *
 * https://github.com/logisim-evolution/
 *
 * This is free software released under GNU GPLv3 license
 */

package com.cburch.logisim.circuit;

import com.cburch.logisim.data.Location;
import java.util.Iterator;

class WireIterator implements Iterator<Location> {
  private int curX;
  private int curY;
  private int destX;
  private int destY;
  private final int deltaX;
  private final int deltaY;
  private boolean destReturned;

  public WireIterator(Location e0, Location e1) {
    curX = e0.getX();
    curY = e0.getY();
    destX = e1.getX();
    destY = e1.getY();
    destReturned = false;
    deltaX = Integer.compare(destX, curX) * 5;
    deltaY = Integer.compare(destY, curY) * 5;
  }

  @Override
  public boolean hasNext() {
    return !destReturned;
  }

  @Override
  public Location next() {
    final var ret = Location.create(curX, curY, false);
    destReturned |= curX == destX && curY == destY;
    if (deltaX > 0) curX = Math.min(destX, curX + deltaX);
    else if (deltaX < 0) curX = Math.max(destX, curX + deltaX);
    if (deltaY > 0) curY = Math.min(destY, curY + deltaY);
    else if (deltaY < 0) curY = Math.max(destY, curY + deltaY);
    return ret;
  }

  @Override
  public void remove() {
    throw new UnsupportedOperationException();
  }
}
