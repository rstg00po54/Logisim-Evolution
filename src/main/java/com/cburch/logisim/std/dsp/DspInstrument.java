/*
 * Logisim-evolution - digital logic design tool and simulator
 * Released under GNU GPLv3.
 */
package com.cburch.logisim.std.dsp;

import static com.cburch.logisim.util.StringUtil.constantGetter;

import com.cburch.logisim.data.Attribute;
import com.cburch.logisim.data.Attributes;
import com.cburch.logisim.data.Value;
import com.cburch.logisim.instance.InstancePainter;
import com.cburch.logisim.instance.InstanceState;
import com.cburch.logisim.instance.Port;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.util.Locale;

/** A bounded capture instrument. Scope/XY use the latest samples; FFT uses complete frames. */
public final class DspInstrument extends DspComponent implements com.cburch.logisim.circuit.TickAware {
  public static final String _ID = "DspInstrument";
  enum Mode { SCOPE, FFT, XY }
  enum Trigger { AUTO, NORMAL, SINGLE }
  enum TriggerSource { A, B, C, D, E, F, G, H }
  enum Layout { OVERLAY, STACKED, SINGLE }
  static final Attribute<Layout> LAYOUT = Attributes.forOption("layout", constantGetter("通道布局"), Layout.values());
  static final Attribute<Integer> CHANNELS = Attributes.forIntegerRange("channels", constantGetter("通道数"), 1, 8);
  public static final Attribute<Integer> W = Attributes.forIntegerRange("width", constantGetter("宽度"), 360, 1920);
  public static final Attribute<Integer> H = Attributes.forIntegerRange("height", constantGetter("高度"), 230, 1080);
  static final Attribute<Integer> SELECT = Attributes.forIntegerRange("selectedChannel", constantGetter("单独显示通道"), 1, 8);
  static final Attribute<Integer> MASK = Attributes.forIntegerRange("channelMask", constantGetter("通道显示掩码"), 0, 255);
  static final Color[] COLORS = {new Color(98,230,178),new Color(111,181,255),Color.YELLOW,Color.MAGENTA,Color.ORANGE,Color.CYAN,Color.PINK,Color.WHITE};
  enum Edge { RISING, FALLING }
  static final Attribute<Trigger> TRIGGER = Attributes.forOption("trigger", constantGetter("触发模式"), Trigger.values());
  static final Attribute<TriggerSource> SOURCE = Attributes.forOption("triggerSource", constantGetter("触发源"), TriggerSource.values());
  static final Attribute<Edge> EDGE = Attributes.forOption("triggerEdge", constantGetter("触发边沿"), Edge.values());
  static final Attribute<Double> LEVEL = Attributes.forDouble("triggerLevel", constantGetter("触发电平"));
  static final Attribute<Integer> POSITION = Attributes.forIntegerRange("triggerPosition", constantGetter("触发位置 (%)"), 0, 100);
  enum Window { HANN, RECTANGULAR }

  static final Attribute<Boolean> ALIGN_INPUTS =
      Attributes.forBoolean("alignScopeInputs", constantGetter("示波器输入脚对齐波形（移动引脚）"));
  static final Attribute<Integer> XY_FADE = Attributes.forIntegerRange(
      "xyFadeMs", constantGetter("星座图余辉时间 (ms)"), 0, 5000);
  static final Attribute<Mode> MODE =
      Attributes.forOption("mode", constantGetter("显示模式"), Mode.values());
  static final Attribute<Window> WINDOW =
      Attributes.forOption("window", constantGetter("FFT 窗函数"), Window.values());
  static final Attribute<Integer> TIMEBASE = Attributes.forIntegerRange(
      "timebase", constantGetter("屏幕采样点数"), 16, 65536);
  static final Attribute<Boolean> AUTO_Y =
      Attributes.forBoolean("scopeAutoY", constantGetter("示波器自动垂直量程"));
  static final Attribute<Double> RANGE =
      Attributes.forDouble("range", constantGetter("垂直 / XY 量程 (±)"));

  private static final int N = 65536;
  private static final int WIDTH = 360;
  private static final int HEIGHT = 230;
  private static final Color SCREEN = new Color(11, 23, 29);
  private static final Color GRID = new Color(41, 65, 73);
  private static final Color INK = new Color(211, 228, 232);
  private static final Color A_COLOR = new Color(98, 230, 178);
  private static final Color B_COLOR = new Color(111, 181, 255);

  record Capture(double[] a, double[] b, boolean dual, double[] spectrum,
                         double rate, Window window, double[][] extra, long firstSample) {}

  static final class Data extends ClockedData {
    boolean pendingSample;
    volatile double displayedRange;
    long[] xyTime;
    boolean fadePending;
    Capture startCapture;
    Capture browseCapture;
    int browseOffset;
    double[] a = new double[N];
    double[] b = new double[N];
    double[][] extra = new double[6][N];
    double[] spectrum;
    int next;
    long totalSamples;
    Capture triggered;
    int pending = -1;
    double previous = Double.NaN;
    String triggerConfig = "";
    int count;
    boolean dual;
    int connectedMask = -1;
    double rate = Double.NaN;
    Window window;

    synchronized void clear() {
      xyTime = null;
      startCapture = null;
      browseCapture = null;
      browseOffset = 0;
      totalSamples = 0;
      next = 0;
      count = 0;
      spectrum = null;
      triggered = null;
      pending = -1;
      previous = Double.NaN;
    }

    synchronized void configure(boolean connected, double sampleRate, Window selected) {
      if (dual != connected || Double.compare(rate, sampleRate) != 0 || window != selected) {
        clear();
        dual = connected;
        rate = sampleRate;
        window = selected;
      }
    }

    synchronized void add(double x, double y, double[] more, Mode mode) {
      // Save the first buffer only when the next sample would overwrite it.
      if (mode == Mode.SCOPE && totalSamples == N) startCapture = snapshot(N);
      if (mode == Mode.XY) {
        if (xyTime == null) xyTime = new long[N];
        xyTime[next] = System.nanoTime();
      } else {
        xyTime = null;
      }
      a[next] = Double.isFinite(x) ? x : Double.NaN;
      b[next] = Double.isFinite(y) ? y : Double.NaN;
      for(int i=0;i<6;i++) extra[i][next]=more[i];
      next = (next + 1) % N;
      count = Math.min(N, count + 1);
      totalSamples++;
      if (mode == Mode.FFT && next % DspMath.FRAME_SIZE == 0) {
        spectrum = DspMath.spectrum(java.util.Arrays.copyOfRange(a, (next+N-DspMath.FRAME_SIZE)%N, (next+N-DspMath.FRAME_SIZE)%N+DspMath.FRAME_SIZE), (dual ? java.util.Arrays.copyOfRange(b, (next+N-DspMath.FRAME_SIZE)%N, (next+N-DspMath.FRAME_SIZE)%N+DspMath.FRAME_SIZE) : new double[DspMath.FRAME_SIZE]), window == Window.HANN);
      }
    }

    synchronized void trigger(Trigger mode, TriggerSource source, Edge edge, double level, int position, int samples, double x, double y, double[] more) {
      String config = mode + ":" + source + ":" + edge + ":" + level + ":" + position + ":" + samples;
      if (!config.equals(triggerConfig)) {
        triggerConfig = config; triggered = null; pending = -1; previous = Double.NaN;
      }
      double v = source == TriggerSource.A ? x : source == TriggerSource.B ? (dual ? y : Double.NaN) : more[source.ordinal()-2];
      int pre = (samples - 1) * position / 100;
      boolean crossing = Double.isFinite(previous) && Double.isFinite(v) &&
          (edge == Edge.RISING ? previous < level && v >= level : previous > level && v <= level);
      previous = v;
      if (mode == Trigger.SINGLE && triggered != null) return;
      if (pending < 0 && crossing && count >= pre + 1) pending = samples - 1 - pre;
      else if (pending > 0) pending--;
      if (pending == 0 && count >= samples) {
        triggered = snapshot(samples);
        pending = -1;
      }
    }

    synchronized Capture snapshot(int limit) {
      int length = Math.min(count, limit);
      double[] sa = new double[length];
      double[] sb = new double[length];
      double[][] se = new double[6][length];
      int start = (next - length + N) % N;
      for (int j = 0; j < length; j++) {
        int index = (start + j) % N;
        sa[j] = a[index];
        sb[j] = b[index];
        for(int i=0;i<6;i++) se[i][j]=extra[i][index];
      }
      // FFT arrays are replaced rather than mutated after publication.
      return new Capture(sa, sb, dual, spectrum, rate, window, se, totalSamples-length);
    }

    synchronized void home(int samples) {
      if (count < 2) return;
      browseCapture = startCapture != null ? startCapture : snapshot(N);
      browseOffset = Math.max(0, browseCapture.a.length - samples);
    }

    synchronized Capture browse(int samples) {
      Capture c=browseCapture;
      int end=Math.max(0,c.a.length-browseOffset);
      int start=Math.max(0,end-samples);
      double[][] extra=new double[6][];
      for(int i=0;i<6;i++) extra[i]=java.util.Arrays.copyOfRange(c.extra[i],start,end);
      return new Capture(java.util.Arrays.copyOfRange(c.a,start,end),java.util.Arrays.copyOfRange(c.b,start,end),c.dual,c.spectrum,c.rate,c.window,extra,c.firstSample+start);
    }

    @Override
    public synchronized Data clone() {
      Data copy = (Data) super.clone();
      copy.xyTime = xyTime == null ? null : xyTime.clone();
      copy.fadePending = false;
      copy.a = a.clone();
      copy.b = b.clone();
      copy.extra = extra.clone();
      for(int i=0;i<6;i++) copy.extra[i]=extra[i].clone();
      copy.spectrum = spectrum == null ? null : spectrum.clone();
      return copy;
    }
  }

  private static double scopeRange(InstanceState state) {
    if (state.getAttributeValue(AUTO_Y) && state.getData() instanceof Data d
        && d.displayedRange > 0) return d.displayedRange;
    return state.getAttributeValue(RANGE);
  }

  public static void zoomVertical(InstanceState state, double rotation) {
    double range = scopeRange(state);
    if (!Double.isFinite(range) || range <= 0) range = 1.25;
    double next = Math.max(1e-45, Math.min(4e38, range * Math.pow(1.25, rotation)));
    state.getAttributeSet().setValue(RANGE, next);
    if (state.getAttributeValue(AUTO_Y)) state.getAttributeSet().setValue(AUTO_Y, false);
    state.fireInvalidated();
  }

  private static double fitRange(Capture c, int channels, Layout layout, int selected, int mask) {
    double peak = 0;
    for (int i = 0; i < channels; i++) {
      if (layout == Layout.SINGLE ? i != selected - 1 : (mask & (1 << i)) == 0) continue;
      double[] values = i == 0 ? c.a : i == 1 ? c.b : c.extra[i - 2];
      for (double v : values) {
        if (Double.isFinite(v)) peak = Math.max(peak, Math.abs(v));
      }
    }
    // Round upward in 1/8-octave steps to avoid jitter near a peak.
    if (peak == 0) return 1.0;
    return Math.pow(2, Math.ceil(8 * Math.log(peak * 1.1) / Math.log(2)) / 8);
  }

  public static boolean hitScope(InstanceState state, int wx, int wy, boolean buttons) {
    if (state.getAttributeValue(MODE) != Mode.SCOPE) return false;
    var b = state.getInstance().getBounds();
    double x = (wx - b.getX()) * 360.0 / b.getWidth();
    double y = (wy - b.getY()) * 230.0 / b.getHeight();
    return x >= 52 && x <= 344 && y >= 38 && y < (buttons ? 208 : 195);
  }

  /** Zoom around the pointer using the visible sample count, including partial captures. */
  public static boolean zoomAt(InstanceState state, int worldX, int worldY, double rotation) {
    if (rotation == 0 || !hitScope(state, worldX, worldY, false)) return false;
    var b = state.getInstance().getBounds();
    double x = (worldX - b.getX()) * 360.0 / b.getWidth();
    int old = state.getAttributeValue(TIMEBASE);
    int samples;
    if (!(state.getData() instanceof Data d)) return true;
    synchronized (d) {
      int length = d.browseCapture == null ? d.count : d.browseCapture.a.length;
      if (length <= 16) return true;
      int visible = Math.min(old, length);
      samples = (int) Math.max(16, Math.min(length, Math.round(visible * Math.pow(1.25, rotation))));
      if (samples == visible) return true;
      if (d.browseCapture == null) {
        d.browseCapture = d.snapshot(N);
        d.browseOffset = 0;
      }
      int oldEnd = Math.max(0,length-d.browseOffset);
      int oldStart = Math.max(0,oldEnd-old);
      double fraction = (x-52)/292;
      double anchor = oldStart + fraction*Math.max(0,oldEnd-oldStart-1);
      int end = (int)Math.round(anchor+(1-fraction)*(samples-1)+1);
      end = Math.max(Math.min(length,samples),Math.min(length,end));
      d.browseOffset = length-end;
    }
    state.getAttributeSet().setValue(TIMEBASE,samples);
    state.fireInvalidated();
    return true;
  }

  public static class ScopePoker extends com.cburch.logisim.instance.InstancePoker {
    private boolean resizing;
    private boolean draggingLevel;
    private boolean draggingPosition;
    private boolean panning;
    private int panX;
    private int panOffset;
    @Override public void mousePressed(InstanceState state, java.awt.event.MouseEvent e) {
      var b=state.getInstance().getBounds();
      resizing=e.getX()>=b.getX()+b.getWidth()-18 && e.getY()>=b.getY()+b.getHeight()-18;
      double x=(e.getX()-b.getX())*360.0/b.getWidth(), y=(e.getY()-b.getY())*230.0/b.getHeight();
      boolean scope=state.getAttributeValue(MODE)==Mode.SCOPE;
      draggingLevel=scope && !resizing && x>=35 && x<=55 && Math.abs(y-py(state.getAttributeValue(LEVEL),scopeRange(state),38,144))<=10;
      draggingPosition=scope && !resizing && y>=30 && y<=45 && Math.abs(x-(52+292*state.getAttributeValue(POSITION)/100.0))<=10;
      panning=scope && !resizing && !draggingLevel && !draggingPosition && x>=52 && x<=344 && y>=38 && y<195;
      panX=e.getX();
      if(panning && state.getData() instanceof Data d) synchronized(d) {
        panOffset=d.browseCapture==null ? 0 : d.browseOffset;
      }
    }
    @Override public void mouseDragged(InstanceState state, java.awt.event.MouseEvent e) {
      var b=state.getInstance().getBounds();
      if(draggingLevel || draggingPosition) {
        double x=(e.getX()-b.getX())*360.0/b.getWidth(), y=(e.getY()-b.getY())*230.0/b.getHeight();
        if(draggingLevel) state.getAttributeSet().setValue(LEVEL,scopeRange(state)*(1-2*Math.max(0,Math.min(144,y-38))/144));
        if(draggingPosition) state.getAttributeSet().setValue(POSITION,(int)Math.round(100*Math.max(0,Math.min(292,x-52))/292));
        state.fireInvalidated(); return;
      }
      if(panning) {
        if(state.getData() instanceof Data d) synchronized(d) {
          int samples=state.getAttributeValue(TIMEBASE);
          if (d.browseCapture == null && d.count <= samples) return;
          if(d.browseCapture==null) d.browseCapture=d.snapshot(N);
          int delta=(int)Math.round((e.getX()-panX)*360.0/b.getWidth()*samples/292.0);
          d.browseOffset=Math.max(0,Math.min(Math.max(0,d.browseCapture.a.length-samples),panOffset+delta));
        }
        state.fireInvalidated(); return;
      }
      if(!resizing) return;
      state.getAttributeSet().setValue(W,Math.max(360,Math.min(1920,com.cburch.logisim.gui.main.Canvas.snapXToGrid(e.getX())-b.getX())));
      state.getAttributeSet().setValue(H,Math.max(230,Math.min(1080,com.cburch.logisim.gui.main.Canvas.snapYToGrid(e.getY())-b.getY())));
      state.fireInvalidated();
    }
    @Override public void mouseReleased(InstanceState state, java.awt.event.MouseEvent e) {
      if(draggingLevel || draggingPosition) { mouseDragged(state,e); draggingLevel=false; draggingPosition=false; return; }
      if(resizing) { resizing=false; return; }
      if(panning) { if (e.getX()!=panX) mouseDragged(state,e); panning=false; return; }
      if (state.getAttributeValue(MODE) != Mode.SCOPE) return;
      var bounds = state.getInstance().getBounds();
      int x = (e.getX() - bounds.getX())*360/bounds.getWidth(), y = (e.getY() - bounds.getY())*230/bounds.getHeight();
      if(y>=22 && y<37 && x>=52 && x<344) {
        int ch=(x-52)/36;
        if(ch<state.getAttributeValue(CHANNELS)) {
          if(state.getAttributeValue(LAYOUT)==Layout.SINGLE) state.getAttributeSet().setValue(SELECT,ch+1);
          else state.getAttributeSet().setValue(MASK,state.getAttributeValue(MASK)^(1<<ch));
        }
        state.fireInvalidated(); return;
      }
      if(y<22 && x>=175 && x<235) { var l=state.getAttributeValue(LAYOUT); state.getAttributeSet().setValue(LAYOUT,Layout.values()[(l.ordinal()+1)%3]); state.fireInvalidated(); return; }
      if (x >= 52 && x <= 344 && y >= 38 && y <= 182) {
        state.getAttributeSet().setValue(LEVEL, scopeRange(state) * (1 - 2.0 * (y-38)/144));
        state.getAttributeSet().setValue(POSITION, (x-52)*100/292);
      } else if (y >= 195 && y <= 207 && x >= 52 && x <= 344) {
        if (x < 94) {
          if (state.getData() instanceof Data d) synchronized(d) {
            if(d.browseCapture!=null) { d.browseCapture=null; d.browseOffset=0; }
            else d.clear();
          }
        } else if (x < 138) {
          if (state.getData() instanceof Data d) d.home(state.getAttributeValue(TIMEBASE));
        } else if (x < 182) {
          var m = state.getAttributeValue(TRIGGER);
          state.getAttributeSet().setValue(TRIGGER, Trigger.values()[(m.ordinal()+1)%3]);
        } else if (x < 246) {
          int old = state.getAttributeValue(TIMEBASE);
          int samples = x < 214 ? Math.max(16, old / 2) : Math.min(N, old * 2);
          if (state.getData() instanceof Data d) synchronized (d) {
            if (d.browseCapture != null) {
              int length = d.browseCapture.a.length;
              int start = Math.max(0, length - d.browseOffset - old);
              samples = Math.max(16, Math.min(samples, length));
              d.browseOffset = Math.max(0, length - start - samples);
            }
          }
          state.getAttributeSet().setValue(TIMEBASE, samples);
        } else if (x < 288) {
          state.getAttributeSet().setValue(EDGE, state.getAttributeValue(EDGE)==Edge.RISING ? Edge.FALLING : Edge.RISING);
        } else {
          boolean active = state.getAttributeValue(AUTO_Y);
          if (active) state.getAttributeSet().setValue(RANGE, scopeRange(state));
          state.getAttributeSet().setValue(AUTO_Y, !active);
        }
      }
      state.fireInvalidated();
    }
  }

  public DspInstrument() {
    super(_ID, "示波器 / FFT / 星座图", "FFT", WIDTH, HEIGHT);
    setInstancePoker(ScopePoker.class);
    setAttributes(new Attribute<?>[] {MODE, RANGE, WINDOW, TIMEBASE, TRIGGER, SOURCE, EDGE, LEVEL, POSITION, CHANNELS, LAYOUT, SELECT, MASK, W, H, XY_FADE, ALIGN_INPUTS, AUTO_Y},
        new Object[] {Mode.SCOPE, 1.25, Window.HANN, 128, Trigger.AUTO, TriggerSource.A, Edge.RISING, 0.0, 50, 4, Layout.OVERLAY, 1, 255, 480, 320, 300, true, false});
    setPorts(new Port[] {
        input(0, 60, "Channel A / I (float32)"),
        input(0, 100, "Channel B / Q (optional; float32)"),
        control(0, 190, "Active-high clear (optional)")
    });
  }

  @Override public com.cburch.logisim.data.Bounds getOffsetBounds(com.cburch.logisim.data.AttributeSet attrs) {
    return com.cburch.logisim.data.Bounds.create(0,0,attrs.getValue(W),attrs.getValue(H));
  }
  // Keep physical positions independent of channel visibility and trigger settings.
  private static int inputY(int channel, int count, int height, boolean aligned) {
    if (!aligned) return 20 + channel * 20;
    double center = 38 + (channel + 0.5) * 144 / count;
    return 10 * (int) Math.round(center * height / 2300.0);
  }

  private void updatePorts(com.cburch.logisim.instance.Instance instance) {
    int n=instance.getAttributeValue(CHANNELS);
    Port[] ports=new Port[3+Math.max(0,n-2)];
    boolean aligned = instance.getAttributeValue(ALIGN_INPUTS) && instance.getAttributeValue(MODE) == Mode.SCOPE;
    int height = instance.getAttributeValue(H);
    ports[2] = control(0, aligned ? 10 * (height / 10 - 2) : 210, "CLR");
    for (int i = 0; i < n; i++) {
      ports[i < 2 ? i : i + 1] = input(0, inputY(i, n, height, aligned), "CH" + (i + 1));
    }
    instance.setPorts(ports);
  }
  @Override protected void configureNewInstance(com.cburch.logisim.instance.Instance instance) {
    super.configureNewInstance(instance); updatePorts(instance);
  }
  @Override protected void instanceAttributeChanged(com.cburch.logisim.instance.Instance instance, Attribute<?> attr) {
    if (attr == CHANNELS || attr == ALIGN_INPUTS
        || ((attr == H || attr == MODE) && instance.getAttributeValue(ALIGN_INPUTS))) updatePorts(instance);
    if(attr==W || attr==H) instance.recomputeBounds();
    super.instanceAttributeChanged(instance,attr);
  }
  @Override
  public boolean tick(com.cburch.logisim.circuit.CircuitState circuit, int ticks,
      com.cburch.logisim.comp.Component component) {
    if ((ticks & 1) == 0) return false;
    var state = circuit.getReusableInstanceState(component);
    var data = (Data) state.getData();
    if (data == null) { data = new Data(); state.setData(data); }
    data.pendingSample = true;
    return true;
  }

  @Override
  public void propagate(InstanceState state) {
    Data data = (Data) state.getData();
    if (data == null) {
      data = new Data();
      state.setData(data);
    }
    boolean edge = data.pendingSample;
    data.pendingSample = false;
    boolean dual = state.isPortConnected(1);
    int connectedMask = state.isPortConnected(0) ? 1 : 0;
    if (dual) connectedMask |= 2;
    for(int i=2;i<state.getAttributeValue(CHANNELS);i++) if(state.isPortConnected(i+1)) connectedMask |= 1<<i;
    synchronized(data) {
      if(data.connectedMask != connectedMask) {
        data.clear();
        data.connectedMask = connectedMask;
      }
    }
    double rate = sampleRate(state);
    data.configure(dual, rate, state.getAttributeValue(WINDOW));
    var rst = reset(state, 2);
    if (rst == Value.TRUE || !DspMath.validRate(rate)) {
      data.clear();
    } else if (rst == Value.FALSE && edge) {
      double x = state.isPortConnected(0) ? number(state.getPortValue(0)) : Double.NaN, y = dual ? number(state.getPortValue(1)) : Double.NaN;
      Mode mode = state.getAttributeValue(MODE);
      double[] more=new double[6]; java.util.Arrays.fill(more,Double.NaN);
      for(int i=2;i<state.getAttributeValue(CHANNELS);i++) if(state.isPortConnected(i+1)) more[i-2]=number(state.getPortValue(i+1));
      data.add(x, y, more, mode);
      if (mode == Mode.SCOPE) data.trigger(state.getAttributeValue(TRIGGER), state.getAttributeValue(SOURCE),
          state.getAttributeValue(EDGE), state.getAttributeValue(LEVEL), state.getAttributeValue(POSITION),
          state.getAttributeValue(TIMEBASE), x, y, more);
    }
  }

  @Override
  public void paintInstance(InstancePainter painter) {
    var bounds = painter.getBounds();
    var g = (Graphics2D) painter.getGraphics().create();
    try {
      g.translate(bounds.getX(), bounds.getY());
      g.scale(bounds.getWidth()/360.0,bounds.getHeight()/230.0);
      g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
      g.setColor(SCREEN);
      g.fillRect(1, 1, WIDTH - 2, HEIGHT - 2);
      g.setColor(GRID);
      g.drawRect(0, 0, WIDTH, HEIGHT);
      Mode mode = painter.getAttributeValue(MODE);
      double rate = sampleRate(painter);
      double range = painter.getAttributeValue(RANGE);
      boolean browsing = false;
      Capture capture = null;
      long[] times = null;
      long now = 0;
      long fade = painter.getAttributeValue(XY_FADE) * 1_000_000L;
      if (painter.getShowState() && painter.getCircuitState() != null
          && painter.getInstance() != null && painter.getData() instanceof Data data) {
        synchronized (data) {
          browsing = data.browseCapture != null;
          if (mode == Mode.XY && data.xyTime != null) {
            now = System.nanoTime();
            int n = Math.min(data.count, 1);
            while (n < data.count) {
              long stamp = data.xyTime[(data.next + N - n - 1) % N];
              if (stamp == 0 || now - stamp >= fade) break;
              n++;
            }
            times = new long[n];
            for (int k = 0; k < n; k++) times[k] = data.xyTime[(data.next + N - n + k) % N];
            double[] i = new double[n], q = new double[n];
            for (int k = 0; k < n; k++) {
              int index = (data.next + N - n + k) % N;
              i[k] = data.a[index];
              q[k] = data.b[index];
            }
            capture = new Capture(i, q, data.dual, null, data.rate, data.window, null, data.totalSamples - n);
            var target = painter.getDestination();
            if (data.dual && n > 1 && !data.fadePending && target != null && target.isShowing()) {
              data.fadePending = true;
              var timer = new javax.swing.Timer(33, event -> {
                synchronized (data) { data.fadePending = false; }
                target.repaint();
              });
              timer.setRepeats(false);
              timer.start();
            }
          } else if (mode != Mode.XY) {
          capture = mode == Mode.SCOPE ? (data.browseCapture != null ? data.browse(painter.getAttributeValue(TIMEBASE)) : data.triggered != null ? data.triggered :
              painter.getAttributeValue(TRIGGER) == Trigger.AUTO ? data.snapshot(painter.getAttributeValue(TIMEBASE)) : null)
              : data.snapshot(DspMath.FRAME_SIZE);
          }
        }
      }
      if (capture != null && (Double.compare(capture.rate, rate) != 0
          || capture.window != painter.getAttributeValue(WINDOW))) capture = null;
      boolean autoY = mode == Mode.SCOPE && painter.getAttributeValue(AUTO_Y);
      if (autoY && capture != null && painter.getData() instanceof Data d) {
        range = fitRange(capture, painter.getAttributeValue(CHANNELS),
            painter.getAttributeValue(LAYOUT), painter.getAttributeValue(SELECT),
            painter.getAttributeValue(MASK));
        d.displayedRange = range;
      }
      g.setFont(FONT.deriveFont(Font.BOLD, 13f));
      g.setColor(INK);
      g.drawString(switch (mode) {
        case SCOPE -> "OSCILLOSCOPE";
        case FFT -> "FFT / SPECTRUM";
        case XY -> "I/Q CONSTELLATION";
      }, 36, 19);
      g.setFont(FONT.deriveFont(10f));
      if (!DspMath.validRate(rate) || (mode != Mode.FFT
          && (!Double.isFinite(range) || range <= 0))) {
        g.drawString("Invalid sample rate or range", 36, 100);
      } else if (mode == Mode.XY) {
        paintXy(g, capture, range, times, now, fade);
      } else if (mode == Mode.FFT) {
        paintFft(g, capture, rate);
      } else {
        paintScope(g, capture, rate, range, painter.getAttributeValue(TIMEBASE), painter.getAttributeValue(CHANNELS), painter.getAttributeValue(LAYOUT), painter.getAttributeValue(SELECT), painter.getAttributeValue(MASK), painter.getAttributeValue(POSITION));
        g.drawString(painter.getAttributeValue(LAYOUT).toString(),175,19);
        g.setColor(Color.YELLOW);
        int tx = 52 + 292 * painter.getAttributeValue(POSITION) / 100;
        int ty = py(painter.getAttributeValue(LEVEL), range, 38, 144);
        g.drawLine(tx, 33, tx, 38);
        g.drawLine(42, ty, 52, ty);
        g.fillPolygon(new int[]{52,46,46},new int[]{ty,ty-4,ty+4},3);
        g.setFont(FONT.deriveFont(8f));
        rightText(g, "Trig "+fmt(painter.getAttributeValue(LEVEL)), 344, 215);
        g.setFont(FONT.deriveFont(10f));
        g.drawString(painter.getAttributeValue(TRIGGER).toString(), 240, 19);
        if (browsing) rightText(g, "HOLD", 344, 19);
        g.setColor(INK);
        String[] buttons = {browsing ? "LIVE" : "ARM", "HOME", "MODE", "T-", "T+", "EDGE", "AUTO Y"};
        int[] starts = {52,94,138,182,214,246,288,344};
        for (int i=0;i<buttons.length;i++) {
          if (i == buttons.length - 1 && autoY) g.setColor(A_COLOR);
          g.drawRect(starts[i],195,starts[i+1]-starts[i]-2,12);
          g.drawString(buttons[i],starts[i]+5,204);
        }
      }
      g.setColor(INK);
      g.drawLine(350,228,358,220);
      g.drawLine(354,228,358,224);
      g.scale(360.0/bounds.getWidth(),230.0/bounds.getHeight());
      int channels = painter.getAttributeValue(CHANNELS);
      boolean aligned = mode == Mode.SCOPE && painter.getAttributeValue(ALIGN_INPUTS);
      int height = bounds.getHeight();
      int clearY = aligned ? 10 * (height / 10 - 2) : 210;
      if (mode == Mode.SCOPE && painter.getAttributeValue(LAYOUT) == Layout.STACKED) {
        int mask = painter.getAttributeValue(MASK);
        int visible = Integer.bitCount(mask & ((1 << channels) - 1));
        double sx = bounds.getWidth() / 360.0;
        int row = 0;
        g.setStroke(new java.awt.BasicStroke(0.75f));
        for (int i = 0; i < channels; i++) {
          int pin = inputY(i, channels, height, aligned);
          if ((mask & (1 << i)) == 0) continue;
          int top = 38 + row * 144 / visible;
          row++;
          int bottom = 38 + row * 144 / visible;
          double center = ((top + bottom) / 2.0) * height / 230.0;
          g.setColor(COLORS[i]);
          var path = new java.awt.geom.CubicCurve2D.Double(
              0, pin, 6 * sx, pin, 7 * sx, center, 13 * sx, center);
          g.draw(path);
          g.setFont(FONT.deriveFont(java.awt.Font.BOLD, (float) Math.min(7 * sx, 10.0 * height / 230)));
          g.drawString(Integer.toString(i + 1), (float) (14 * sx), (float) (center + g.getFont().getSize2D() * 0.35));
        }
        g.setFont(FONT.deriveFont(8f));
      } else {
        for (int i = 0; i < channels; i++) {
          g.drawString(Integer.toString(i + 1), 7, inputY(i, channels, height, aligned) + 3);
        }
      }
      g.setColor(INK);
      g.drawString("CLR", 4, clearY + 3);
    } finally {
      g.dispose();
    }
    painter.drawPorts();
  }

  private static void grid(Graphics2D g, int x, int y, int w, int h, int divisions) {
    g.setColor(GRID);
    for (int j = 0; j <= divisions; j++) {
      int xx = x + j * w / divisions;
      int yy = y + j * h / divisions;
      g.drawLine(xx, y, xx, y + h);
      g.drawLine(x, yy, x + w, yy);
    }
    g.setColor(INK);
    g.drawRect(x, y, w, h);
  }

  private static String fmt(double value) {
    if (Math.abs(value) >= 1e6 || (value != 0 && Math.abs(value) < 0.001)) {
      return String.format(Locale.ROOT, "%.3g", value);
    }
    return String.format(Locale.ROOT, "%.3f", value).replaceAll("\\.?0+$", "");
  }

  private static String hz(double frequency) {
    double abs = Math.abs(frequency);
    if (abs >= 1e9) return fmt(frequency / 1e9) + " GHz";
    if (abs >= 1e6) return fmt(frequency / 1e6) + " MHz";
    if (abs >= 1e3) return fmt(frequency / 1e3) + " kHz";
    return fmt(frequency) + " Hz";
  }

  private static void rightText(Graphics2D g, String value, int x, int y) {
    g.drawString(value, x - g.getFontMetrics().stringWidth(value), y);
  }

  private static int py(double value, double range, int y, int h) {
    double normalized = Math.max(-1, Math.min(1, value / range));
    return y + (int) Math.round((1 - normalized) * h / 2);
  }

  private static void paintTrace(Graphics2D g, double[] values, double range,
                                 int x, int y, int w, int h, int samples, Color color) {
    var trace = (Graphics2D) g.create();
    try {
      trace.clipRect(x, y, w + 1, h + 1);
      trace.setColor(color);
      var path = new java.awt.geom.Path2D.Double();
      boolean havePrevious = false;
      var transform = trace.getTransform();
      double scale = Math.max(0.01, Math.max(Math.hypot(transform.getScaleX(),transform.getShearY()),Math.hypot(transform.getScaleY(),transform.getShearX())));
      trace.setStroke(new java.awt.BasicStroke((float)(1.25/scale),java.awt.BasicStroke.CAP_ROUND,java.awt.BasicStroke.JOIN_ROUND));
      for (int k = Math.max(0, values.length - samples); k < values.length; k++) {
        if (!Double.isFinite(values[k])) { havePrevious=false; continue; }
        double xx = x + (samples - values.length + k) * (double)w / (samples - 1);
        double yy = y + (1 - Math.max(-1,Math.min(1,values[k]/range))) * h / 2.0;
        if (havePrevious) path.lineTo(xx,yy);
        else path.moveTo(xx,yy);
        havePrevious=true;
      }
      trace.draw(path);
    } finally {
      trace.dispose();
    }
  }

  private static void scopeGrid(Graphics2D g,int x,int y,int w,int h,int rows) {
    g.setColor(GRID);
    for(int j=1;j<20;j++) {
      int xx=x+j*w/20;
      g.setColor(j%5==0?GRID:new Color(GRID.getRed(),GRID.getGreen(),GRID.getBlue(),65));
      g.drawLine(xx,y,xx,y+h);
    }
    for(int j=1;j<rows*5;j++) {
      int yy=y+j*h/(rows*5);
      g.setColor(j%5==0?GRID:new Color(GRID.getRed(),GRID.getGreen(),GRID.getBlue(),65));
      g.drawLine(x,yy,x+w,yy);
    }
    g.setColor(INK); g.drawRect(x,y,w,h);
  }

  private static void paintScope(Graphics2D g, Capture c, double rate, double range, int samples, int channels, Layout layout, int selected, int mask, int position) {
    int x=52,y=38,w=292,h=144;
    int shown=c==null?samples:Math.max(2,c.a.length);
    int visible=0;
    for(int i=0;i<channels;i++) if(layout==Layout.SINGLE ? i==selected-1 : (mask&(1<<i))!=0) visible++;
    int row=0;
    if(layout!=Layout.STACKED || visible==0) scopeGrid(g,x,y,w,h,4);
    for(int i=0;i<channels;i++) {
      boolean show=layout==Layout.SINGLE ? i==selected-1 : (mask&(1<<i))!=0;
      g.setColor(show?COLORS[i]:GRID); g.drawString("CH"+(i+1),52+i*36,33);
      if(!show) continue;
      int yy=layout==Layout.STACKED ? y+row*h/visible:y;
      int hh=layout==Layout.STACKED ? (row+1)*h/visible-row*h/visible:h;
      if(layout==Layout.STACKED) scopeGrid(g,x,yy,w,hh,visible==1?4:2);
      if(layout==Layout.STACKED || row==0) {
        g.setFont(FONT.deriveFont(8f));
        g.setColor(INK);
        int divisions=layout==Layout.STACKED && visible>1?2:4;
        for(int j=0;j<=divisions;j++) {
          int tickY=yy+j*hh/divisions;
          rightText(g,fmt(range*(1-2.0*j/divisions)),39,tickY+3);
          g.drawLine(49,tickY,52,tickY);
        }
        g.setFont(FONT.deriveFont(10f));
      }
      if(c!=null) paintTrace(g,i==0?c.a:i==1?c.b:c.extra[i-2],range,x,yy,w,hh,shown,COLORS[i]);
      row++;
    }
    g.setColor(INK);
    g.setFont(FONT.deriveFont(8f));
    double span=1000*(shown-1)/rate;
    for(int j=0;j<=4;j++) {
      int xx=x+j*w/4;
      String label=fmt((c==null?0:1000.0*c.firstSample/rate)+span*j/4.0)+" ms";
      int tw=g.getFontMetrics().stringWidth(label);
      g.drawString(label,Math.max(x,Math.min(x+w-tw,xx-tw/2)),190);
    }
    g.setFont(FONT.deriveFont(10f));
    g.setFont(FONT.deriveFont(8f));
    g.drawString("Samples "+(c==null?0:c.a.length),52,225);
    if(c!=null && c.a.length>0 && c.firstSample==0) { g.setColor(Color.YELLOW); g.drawString("START",54,48); g.setColor(INK); }
    g.drawString(fmt(1000*(shown-1)/rate/4)+" ms/div",155,225);
    rightText(g,"Fs "+hz(rate),344,225);
    g.setFont(FONT.deriveFont(10f));
  }

  private static void paintXy(Graphics2D g, Capture c, double range,
                              long[] times, long now, long fade) {
    int x = 105, y = 30, size = 166;
    grid(g, x, y, size, size, 4);
    g.setColor(INK);
    g.drawString("Q", x - 14, y + 8);
    g.drawString("I", x + size + 6, y + size / 2);
    g.drawString("-" + fmt(range), x, 209);
    g.drawString("+" + fmt(range), x + size - 25, 209);
    if (c == null || !c.dual) {
      g.drawString("Connect I and Q, then run simulation", 83, 223);
      return;
    }
    var plot = (Graphics2D) g.create();
    try {
      plot.clipRect(x, y, size + 1, size + 1);
      plot.setStroke(new java.awt.BasicStroke(1.1f, java.awt.BasicStroke.CAP_ROUND,
          java.awt.BasicStroke.JOIN_ROUND));
      var path = new java.awt.geom.Path2D.Double();
      double px = 0, py = 0;
      boolean connected = false;
      int lastShade = -1;
      for (int k = 0; k < c.a.length; k++) {
        double a = c.a[k], b = c.b[k];
        if (!Double.isFinite(a) || !Double.isFinite(b)
            || Math.abs(a) > range || Math.abs(b) > range) {
          connected = false;
          continue;
        }
        double xx = x + (a / range + 1) * size / 2;
        double yy = y + (1 - b / range) * size / 2;
        if (connected && fade > 0) {
          int shade = (int) (63 * (1.0 - (double) (now - times[k - 1]) / fade));
          if (shade != lastShade) {
            if (lastShade >= 0) plot.draw(path);
            path.reset();
            plot.setColor(new Color(98, 230, 178, shade * 4));
            lastShade = shade;
            path.moveTo(px, py);
          }
          if (Math.hypot(xx - px, yy - py) <= 12) path.lineTo(xx, yy);
          else {
            path.moveTo(xx, yy);
            path.lineTo(xx, yy);
          }
        } else if (lastShade >= 0) {
          path.moveTo(xx, yy);
        }
        px = xx;
        py = yy;
        connected = true;
      }
      if (lastShade >= 0) plot.draw(path);
      if (connected) {
        plot.setColor(Color.YELLOW);
        plot.fill(new java.awt.geom.Ellipse2D.Double(px - 2, py - 2, 4, 4));
      }
    } finally {
      plot.dispose();
    }
    g.drawString("Trail " + (fade / 1_000_000L) + " ms", 150, 223);
  }

  private static void paintFft(Graphics2D g, Capture c, double rate) {
    int x = 52, y = 38, w = 292, h = 144;
    double top = 0;
    double[] spectrum = c == null ? null : c.spectrum;
    int peak = 0;
    if (spectrum != null) {
      for (int j = 1; j < spectrum.length; j++) {
        if (spectrum[j] > spectrum[peak]) peak = j;
      }
      top = Math.max(0, 20 * Math.ceil(DspMath.dbfs(spectrum[peak]) / 20));
    }
    double bottom = top - 80;
    grid(g, x, y, w, h, 4);
    g.setColor(INK);
    g.drawString(fmt(top) + " dBFS", x, y - 4);
    g.drawString(fmt(bottom), x, y + h + 12);
    g.drawString(hz(-rate / 2), x, 209);
    g.drawString("0 Hz", x + w / 2 - 12, 209);
    rightText(g, hz(rate / 2), x + w, 209);
    if (spectrum == null) {
      g.drawString(c != null && c.a.length == DspMath.FRAME_SIZE
          ? "Invalid sample in frame" : "Waiting for 512 samples", 51, 223);
      return;
    }
    g.setColor(A_COLOR);
    for (int j = 0; j < spectrum.length; j++) {
      int xx = x + j * w / spectrum.length;
      double db = Math.max(bottom, Math.min(top, DspMath.dbfs(spectrum[j])));
      int yy = y + (int) Math.round((top - db) * h / (top - bottom));
      g.drawLine(xx, y + h, xx, yy);
    }
    g.setColor(INK);
    // On a real input, show distinct positive-frequency peaks (the plot remains two-sided).
    int first = dominantPeak(spectrum, c.dual ? 0 : spectrum.length / 2, -1);
    int second = dominantPeak(spectrum, c.dual ? 0 : spectrum.length / 2, first);
    String status = first < 0 ? "No signal above -80 dBFS" : peakText(spectrum, first, rate);
    if (second >= 0) status += "  |  " + peakText(spectrum, second, rate);
    g.drawString(status, 52, 223);
  }

  private static int dominantPeak(double[] spectrum, int start, int exclude) {
    int best = -1;
    for (int k = start; k < spectrum.length; k++) {
      if ((exclude >= 0 && Math.abs(k - exclude) <= 2)
          || DspMath.dbfs(spectrum[k]) < -80) continue;
      double prev = k == 0 ? 0 : spectrum[k - 1];
      double next = k == spectrum.length - 1 ? 0 : spectrum[k + 1];
      if (spectrum[k] >= prev && spectrum[k] >= next
          && (best < 0 || spectrum[k] > spectrum[best])) best = k;
    }
    return best;
  }

  private static String peakText(double[] spectrum, int k, double rate) {
    return hz(DspMath.binFrequency(k, spectrum.length, rate)) + " "
        + String.format(Locale.ROOT, "%.1f dBFS", DspMath.dbfs(spectrum[k]));
  }
}
