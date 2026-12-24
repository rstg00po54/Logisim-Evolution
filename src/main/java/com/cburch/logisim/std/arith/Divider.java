/*
 * Logisim-evolution - digital logic design tool and simulator
 * Copyright by the Logisim-evolution developers
 *
 * https://github.com/logisim-evolution/
 *
 * This is free software released under GNU GPLv3 license
 */

package com.cburch.logisim.std.arith;

import static com.cburch.logisim.std.Strings.S;

import com.cburch.logisim.data.Attribute;
import com.cburch.logisim.data.AttributeSet;
import com.cburch.logisim.data.BitWidth;
import com.cburch.logisim.data.Bounds;
import com.cburch.logisim.data.Direction;
import com.cburch.logisim.data.Location;
import com.cburch.logisim.data.Value;
import com.cburch.logisim.gui.icons.ArithmeticIcon;
import com.cburch.logisim.instance.Instance;
import com.cburch.logisim.instance.InstanceFactory;
import com.cburch.logisim.instance.InstancePainter;
import com.cburch.logisim.instance.InstanceState;
import com.cburch.logisim.instance.Port;
import com.cburch.logisim.instance.StdAttr;
import com.cburch.logisim.prefs.AppPreferences;
import com.cburch.logisim.tools.key.BitWidthConfigurator;

import java.awt.Color;
import java.awt.Graphics;
import java.math.BigInteger;

public class Divider extends InstanceFactory {
  /**
   * Unique identifier of the tool, used as reference in project files. Do NOT change as it will
   * prevent project files from loading.
   *
   * <p>Identifier value must MUST be unique string among all tools.
   */
  public static final String _ID = "Divider";

  static Value[] computeResult(BitWidth width, Value a, Value b, Value upper, boolean unsigned) {
    int w = width.getWidth();
    boolean hasUpper = !(upper == Value.NIL || upper.isUnknown());
    if (!hasUpper) upper = Value.createKnown(width, 0);
    if (a.isFullyDefined() && b.isFullyDefined() && upper.isFullyDefined()) {
      if (w <= 32) {
        if (unsigned) {
          long bb = b.toLongValue();
          long den = bb == 0 ? 1 : bb;
          long num = hasUpper ? (upper.toLongValue() << w) | a.toLongValue() : a.toLongValue();
          long res = Long.divideUnsigned(num, den);
          long rem = Long.remainderUnsigned(num, den);
          return new Value[] {Value.createKnown(width, res), Value.createKnown(width, rem)};
        } else {
          long bb = b.toSignExtendedLongValue();
          long den = bb == 0 ? 1 : bb;
          long num = hasUpper ? (upper.toSignExtendedLongValue() << w) | a.toLongValue() : a.toSignExtendedLongValue();
          long res = num / den;
          long rem = num % den;
          return new Value[] {Value.createKnown(width, res), Value.createKnown(width, rem)};
        }
      }
      BigInteger bb = b.toBigInteger(unsigned);
      BigInteger den = bb.equals(BigInteger.ZERO) ? BigInteger.ONE : bb;
      BigInteger num = hasUpper ? upper.toBigInteger(unsigned).shiftLeft(w).or(a.toBigInteger(true))
          : a.toBigInteger(unsigned);

      BigInteger[] res = num.divideAndRemainder(den);
      long result = res[0].longValue();
      long rem = res[1].longValue();
      return new Value[] {Value.createKnown(width, result), Value.createKnown(width, rem)};
    } else if (a.isErrorValue() || b.isErrorValue() || upper.isErrorValue()) {
      return new Value[] {Value.createError(width), Value.createError(width)};
    } else {
      return new Value[] {Value.createUnknown(width), Value.createUnknown(width)};
    }
  }

  static final int PER_DELAY = 1;
  public static final int IN0 = 0;
  public static final int IN1 = 1;
  public static final int OUT = 2;
  public static final int UPPER = 3;
  public static final int REM = 4;

  public Divider() {
    super(_ID, S.getter("dividerComponent"));
    setAttributes(
        new Attribute[] {StdAttr.WIDTH, Comparator.MODE_ATTR, Adder.BODY_WIDTH, Adder.BODY_HEIGHT},
        new Object[] {BitWidth.create(8), Comparator.UNSIGNED_OPTION, 2, 2});
    setKeyConfigurator(new BitWidthConfigurator(StdAttr.WIDTH));
    setIcon(new ArithmeticIcon("÷"));

    setPorts(makePorts(40, 40));
  }

  private static int bodyWidth(AttributeSet attrs) {
    return attrs.getValue(Adder.BODY_WIDTH) * Adder.BODY_STEP;
  }

  private static int bodyHeight(AttributeSet attrs) {
    return attrs.getValue(Adder.BODY_HEIGHT) * Adder.BODY_STEP;
  }

  @Override
  public Bounds getOffsetBounds(AttributeSet attrs) {
    final int w = bodyWidth(attrs), h = bodyHeight(attrs);
    return Bounds.create(-w, -h / 2, w, h);
  }

  private void updateGeometry(Instance instance) {
    final var attrs = instance.getAttributeSet();
    instance.recomputeBounds();
    instance.setPorts(makePorts(bodyWidth(attrs), bodyHeight(attrs)));
    instance.fireInvalidated();
  }

  private static Port[] makePorts(int w, int h) {
    Port[] ps = new Port[5];
    ps[IN0] = new Port(-w, -h / 2 + 10, Port.INPUT, StdAttr.WIDTH);
    ps[IN1] = new Port(-w, h / 2 - 10, Port.INPUT, StdAttr.WIDTH);
    ps[OUT] = new Port(0, 0, Port.OUTPUT, StdAttr.WIDTH);
    ps[UPPER] = new Port(-w / 2, -h / 2, Port.INPUT, StdAttr.WIDTH);
    ps[REM] = new Port(-w / 2, h / 2, Port.OUTPUT, StdAttr.WIDTH);
    ps[IN0].setToolTip(S.getter("dividerDividendLowerTip"));
    ps[IN1].setToolTip(S.getter("dividerDivisorTip"));
    ps[OUT].setToolTip(S.getter("dividerOutputTip"));
    ps[UPPER].setToolTip(S.getter("dividerDividendUpperTip"));
    ps[REM].setToolTip(S.getter("dividerRemainderTip"));
    return ps;
  }

  @Override
  protected void configureNewInstance(Instance instance) {
    instance.addAttributeListener();
    updateGeometry(instance);
  }

  @Override
  protected void instanceAttributeChanged(Instance instance, Attribute<?> attr) {
    if (attr == Adder.BODY_WIDTH || attr == Adder.BODY_HEIGHT) updateGeometry(instance);
    else if (attr == Comparator.MODE_ATTR) instance.fireInvalidated();
  }

  @Override
  public void paintInstance(InstancePainter painter) {
    Graphics g = painter.getGraphics();
    g.setColor(new Color(AppPreferences.COMPONENT_COLOR.get()));
    painter.drawBounds();
    g.setColor(new Color(AppPreferences.COMPONENT_SECONDARY_COLOR.get()));
    painter.drawPort(IN0);
    painter.drawPort(IN1);
    painter.drawPort(OUT);
    painter.drawPort(UPPER, S.get("dividerUpperInput"), Direction.NORTH);
    painter.drawPort(REM, S.get("dividerRemainderOutput"), Direction.SOUTH);

    final Location loc = painter.getLocation();
    final int w = bodyWidth(painter.getAttributeSet());
    final int h = bodyHeight(painter.getAttributeSet());
    final boolean signed = !Comparator.UNSIGNED_OPTION.equals(painter.getAttributeValue(Comparator.MODE_ATTR));
    g.setColor(new Color(AppPreferences.COMPONENT_COLOR.get()));
    Multiplier.drawSignedOperation(g, loc.getX() - w / 2, loc.getY(), w, h, signed, "÷", signed);
  }

  @Override
  public void propagate(InstanceState state) {
    // get attributes
    BitWidth dataWidth = state.getAttributeValue(StdAttr.WIDTH);
    boolean unsigned =
        state.getAttributeValue(Comparator.MODE_ATTR).equals(Comparator.UNSIGNED_OPTION);

    // compute outputs
    Value a = state.getPortValue(IN0);
    Value b = state.getPortValue(IN1);
    Value upper = state.getPortValue(UPPER);
    Value[] outs = computeResult(dataWidth, a, b, upper, unsigned);

    // propagate them
    int delay = dataWidth.getWidth() * (dataWidth.getWidth() + 2) * PER_DELAY;
    state.setPort(OUT, outs[0], delay);
    state.setPort(REM, outs[1], delay);
  }
}
