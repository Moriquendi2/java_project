/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.ui;

import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Component;
import java.awt.BasicStroke;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.RoundRectangle2D;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.ArrayList;
import java.util.stream.Collectors;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JSeparator;
import javax.swing.Scrollable;
import javax.swing.SwingConstants;
import javax.swing.JToggleButton;
import javax.swing.JComboBox;
import javax.swing.JTextField;
import javax.swing.JSpinner;
import javax.swing.SpinnerNumberModel;
import javax.swing.Timer;
import javax.swing.border.Border;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import mia.parking.core.ParkingControlService;
import mia.parking.core.domain.DashboardSnapshot;
import mia.parking.core.domain.AirportLayout;
import mia.parking.core.domain.ParkingSession;
import mia.parking.core.port.DeviceSnapshot;
import mia.parking.core.domain.EntryRequest;
import mia.parking.core.domain.EntryResult;
import mia.parking.core.domain.Incident;
import mia.parking.core.domain.ParkingSpace;
import mia.parking.core.domain.ParkingSpaceStatus;
import mia.parking.core.domain.PatrolReport;
import mia.parking.core.domain.UserCategory;
import mia.parking.core.domain.ZoneSnapshot;
import mia.parking.infrastructure.time.SimulationClock;
import mia.parking.simulation.device.SimulatedDeviceGateway;
import mia.parking.simulation.scenario.ScenarioSimulator;
import mia.parking.simulation.scenario.SimulationSettings;

/** Main navigation shell and real-time demonstration console.
 * 中文：构建控制中心 Swing 导航、停车场总览、车位地图和设备仿真页面。
 */
public final class ControlCenterView extends JPanel {

    /**
     * 中文：保存控制中心页面的导航标识和本地化文案键。
     */
    private record Module(String id, String titleKey, String descriptionKey) { }

    /**
     * 中文：将负责成员标签与其连续导航模块组合在一起。
     */
    private record ModuleGroup(List<Module> modules) { }

    /** Runtime-only alert handling state. 中文：保存本次运行期间的告警处理状态。 */
    private enum AlertState { NEW, ACKNOWLEDGED, RESOLVED }

    private static final List<ModuleGroup> MODULE_GROUPS = List.of(
            new ModuleGroup(List.of(
                    new Module("dashboard", "nav.dashboard", "nav.dashboard.description"),
                    new Module("spaces", "nav.spaces", "nav.spaces.description"),
                    new Module("devices", "nav.devices", "nav.devices.description"),
                    new Module("simulation", "nav.simulation", "nav.simulation.description"))),
            new ModuleGroup(List.of(
                    new Module("vehicles", "nav.vehicles", "nav.vehicles.description"),
                    new Module("security", "nav.security", "nav.security.description"),
                    new Module("backup", "nav.backup", "nav.backup.description"))),
            new ModuleGroup(List.of(
                    new Module("fees", "nav.fees", "nav.fees.description"),
                    new Module("users", "nav.users", "nav.users.description"),
                    new Module("logs", "nav.logs", "nav.logs.description"))));

    private static final List<Module> MODULES = MODULE_GROUPS.stream()
            .flatMap(group -> group.modules().stream())
            .toList();

    private final CardLayout pageLayout = new CardLayout();
    private final JPanel pages = new CardHost(pageLayout);
    private final Map<String, JButton> navigationButtons = new HashMap<>();
    private final Map<String, AlertState> alertStates = new HashMap<>();
    private final Map<String, String> patrolAssignments = new HashMap<>();
    private final ParkingControlService service;
    private final SimulatedDeviceGateway devices;
    private final SimulationClock clock;
    private final ScenarioSimulator simulator;
    private JPanel simulationActivityPanel;
    private JLabel simulationStatusLabel;
    private DashboardSnapshot snapshot;
    private String selectedModuleId = "dashboard";
    private String selectedZoneId = "";
    private String securityFilter = "all";
    private String patrolSpaceDraft = "";
    private String patrolPlateDraft = "";
    private String patrolNoteDraft = "";
    private String spaceSearchDraft = "";
    private String spaceStatusFilter = "all";
    private String spaceCategoryFilter = "all";
    private String spaceTypeFilter = "all";
    private Incident.Type patrolTypeDraft = Incident.Type.PATROL_REPORT;
    private String vehiclePlateDraft = "MIA-5826";
    private String vehicleFlightDraft = "DEMO208";
    private String vehicleSubscriptionDraft = "";
    private String vehicleTypeDraft = "CAR";
    private String vehicleTerminalDraft = "";
    private String vehicleGateDraft = "";
    private UserCategory vehicleCategoryDraft = UserCategory.OCCASIONAL;
    private int vehicleDurationDraft = 180;
    private boolean vehicleAccessibleDraft;
    private boolean vehicleChargingDraft;
    private String demoFlightNumberDraft = "MI208";
    private String demoFlightTerminalDraft = "";
    private String demoFlightAirlineDraft = "MIA AIR";
    private UiLanguage language = UiLanguage.CHINESE;
    private Consumer<AirportLayout> layoutConsumer;
    private final Timer liveTimer;
    private JScrollPane contentScroll;
    private JPanel vehicleMetrics;
    private JPanel vehicleList;
    private JPanel securityMetrics;
    private JPanel securityList;
    private JPanel spaceZoneButtons;
    private AirportMapPanel dashboardMap;
    private SpaceInventoryPanel spaceInventory;
    private final AirportMapPanel.State dashboardMapState=new AirportMapPanel.State();
    private final SpaceInventoryPanel.State inventoryState=new SpaceInventoryPanel.State();
    private final DevicesPanel.State devicesState=new DevicesPanel.State();
    private DevicesPanel devicesPanel;
    private JPanel dashboardMetrics,dashboardOperations;
    private JLabel dashboardClockLabel,footerClock;
    private final Timer animationTimer;
    private List<DeviceSnapshot> lastDevices=List.of();
    private final AirportLayout airport;
    private StatisticsPanel statisticsPanel;
    private OperationsTable occupancyTable;
    private SettlementPanel settlementPanel;
    private MembershipPanel membershipPanel;
    private SettlementPanel.State settlementDraft;
    private MembershipPanel.State membershipDraft;
    private RecoveryPanel recoveryPanel;
    private int refreshCount;
    private SimulationSettings simulationDraft;
    private List<ScenarioSimulator.VehicleTrip> lastTrips = List.of();
    private List<Incident> lastIncidents = List.of();
    private List<ParkingSpace> lastSpaces = List.of();
    private List<ParkingSession> lastSessions=List.of();
    private String visibleModuleId="";

    /**
     * 中文：初始化仪表盘、导航、语言控件和刷新计时器。
     */
    public ControlCenterView(ParkingControlService service, SimulatedDeviceGateway devices,
                             SimulationClock clock, ScenarioSimulator simulator) {
        this.service = service;
        this.devices = devices;
        this.clock = clock;
        this.simulator = simulator;
        airport=service.getAirportLayout();
        snapshot = service.getDashboardSnapshot();
        selectedZoneId=airport.zones().isEmpty()?"":airport.zones().getFirst().id();
        vehicleTerminalDraft=airport.terminals().isEmpty()?"":airport.terminals().getFirst().id();
        vehicleGateDraft=airport.gates().stream().filter(AirportLayout.Gate::entryAllowed).findFirst().map(AirportLayout.Gate::id).orElse("");
        demoFlightNumberDraft=simulator.demoFlight().flightNumber();demoFlightTerminalDraft=simulator.demoFlight().terminalId();
        demoFlightAirlineDraft=simulator.demoFlight().airline();
        setLayout(new BorderLayout());
        setBackground(UiTheme.BACKGROUND);
        rebuildInterface();
        liveTimer = new Timer(500, event -> refreshLivePage());
        liveTimer.start();
        animationTimer=new Timer(40,event->{if("dashboard".equals(selectedModuleId)&&dashboardMap!=null)dashboardMap.animate();
            else if("spaces".equals(selectedModuleId)&&spaceInventory!=null)spaceInventory.animate();});
        animationTimer.start();
    }

    /**
     * 中文：按当前语言重新构建控制中心界面。
     */
    private void rebuildInterface() {
        if (settlementPanel != null) { settlementDraft = settlementPanel.state(); settlementPanel.disposePage(); }
        if (membershipPanel != null) { membershipDraft = membershipPanel.state(); membershipPanel.disposePage(); }
        java.awt.Point position = contentScroll == null ? new java.awt.Point() : contentScroll.getViewport().getViewPosition();
        StatisticsPanel.State query = statisticsPanel == null ? null : statisticsPanel.state();
        removeAll();
        navigationButtons.clear();
        pages.removeAll();
        add(buildTop(), BorderLayout.NORTH);
        for (Module module : MODULES) {
            if ("logs".equals(module.id())) {
                statisticsPanel = new StatisticsPanel(service, clock, language, query);
                pages.add(statisticsPanel, module.id());
            } else pages.add(buildModulePage(module), module.id());
        }

        JScrollPane content = new JScrollPane(pages);
        contentScroll = content;
        content.setBorder(BorderFactory.createEmptyBorder());
        content.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        content.getViewport().setBackground(UiTheme.BACKGROUND);
        add(content, BorderLayout.CENTER);
        add(buildFooter(), BorderLayout.SOUTH);
        showModule(selectedModuleId);
        revalidate();
        repaint();
        javax.swing.SwingUtilities.invokeLater(() -> content.getViewport().setViewPosition(position));
    }

    /**
     * 中文：组合页面主体、顶部区域、导航栏和页脚。
     */
    private JPanel buildTop() {
        JPanel top = new JPanel(new BorderLayout());
        top.setBackground(UiTheme.SURFACE);
        top.add(buildHeader(), BorderLayout.NORTH);
        top.add(buildNavigation(), BorderLayout.CENTER);
        return top;
    }

    /**
     * 中文：构建品牌标识、语言切换和页面标题区域。
     */
    private JPanel buildHeader() {
        JPanel header = new JPanel(new BorderLayout(14, 0));
        header.setBackground(UiTheme.SURFACE);
        header.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, UiTheme.LINE),
                BorderFactory.createEmptyBorder(12, 28, 12, 28)));

        JLabel mark = new JLabel(airport.name().substring(0,1), SwingConstants.CENTER);
        mark.setOpaque(true);
        mark.setBackground(UiTheme.BLUE);
        mark.setForeground(Color.WHITE);
        mark.setFont(new java.awt.Font(UiTheme.FONT_FAMILY, java.awt.Font.BOLD, 19));
        mark.setPreferredSize(new Dimension(38, 38));

        JPanel brand = new JPanel();
        brand.setOpaque(false);
        brand.setLayout(new BoxLayout(brand, BoxLayout.Y_AXIS));
        JLabel brandTitle = label(airport.name()+" · "+text("brand.operator"), 15, UiTheme.INK, true);
        JLabel brandSubtitle = label(text("brand.subtitle"), 9, UiTheme.MUTED, false);
        brand.add(brandTitle);
        brand.add(Box.createVerticalStrut(2));
        brand.add(brandSubtitle);

        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 12, 0));
        left.setOpaque(false);
        left.add(mark);
        left.add(brand);

        JLabel statusDot = label("●", 11, UiTheme.GREEN, true);
        JLabel status = label(service.isPersistent() ? bilingual("MySQL 模式 · 历史记录已接入", "MySQL · Persistent history connected") : text("status.demo"), 11, UiTheme.MUTED, false);
        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 7, 0));
        right.setOpaque(false);
        right.add(statusDot);
        right.add(status);
        ButtonGroup languageGroup = new ButtonGroup();
        right.add(languageToggle(UiLanguage.CHINESE, "中文", languageGroup));
        right.add(languageToggle(UiLanguage.ENGLISH, "English", languageGroup));

        header.add(left, BorderLayout.WEST);
        header.add(right, BorderLayout.EAST);
        return header;
    }

    /**
     * 中文：创建一个语言选项按钮并加入按钮组。
     */
    private JToggleButton languageToggle(UiLanguage choice, String caption, ButtonGroup group) {
        JToggleButton button = new JToggleButton(caption, language == choice);
        button.setFont(UiTheme.SMALL_BOLD);
        button.setFocusPainted(false);
        button.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(UiTheme.LINE),
                BorderFactory.createEmptyBorder(5, 8, 5, 8)));
        button.setForeground(language == choice ? UiTheme.BLUE : UiTheme.MUTED);
        button.setBackground(language == choice ? new Color(246, 249, 255) : UiTheme.SURFACE);
        group.add(button);
        button.addActionListener(event -> {
            if (button.isSelected() && language != choice) {
                language = choice;
                rebuildInterface();
                if(javax.swing.SwingUtilities.getWindowAncestor(this) instanceof javax.swing.JFrame frame)
                    frame.setTitle(airport.name()+" · "+text("brand.operator"));
            }
        });
        return button;
    }

    /**
     * 中文：构建可横向滚动的模块导航栏。
     */
    private JScrollPane buildNavigation() {
        JPanel row = new JPanel(new GridBagLayout());
        row.setBackground(UiTheme.SURFACE);
        row.setBorder(BorderFactory.createEmptyBorder(0, 24, 0, 24));

        for (int index = 0; index < MODULE_GROUPS.size(); index++) {
            ModuleGroup group = MODULE_GROUPS.get(index);
            JPanel groupPanel = new JPanel(new BorderLayout());
            groupPanel.setBackground(UiTheme.SURFACE);
            if (index > 0) {
                groupPanel.setBorder(BorderFactory.createCompoundBorder(
                        BorderFactory.createMatteBorder(0, 1, 0, 0, UiTheme.LINE),
                        BorderFactory.createEmptyBorder(0, 12, 0, 0)));
            }

            JPanel buttons = new JPanel(new GridLayout(1, group.modules().size(), 2, 0));
            buttons.setBackground(UiTheme.SURFACE);
            for (Module module : group.modules()) {
                JButton button = new UiButton(text(module.titleKey()));
                button.setFont(UiTheme.SMALL_BOLD);
                button.putClientProperty("navigation",true);
                button.setIcon(new UiIcon(module.id(),17));
                button.setIconTextGap(8);
                button.setPreferredSize(new Dimension(button.getFontMetrics(UiTheme.SMALL_BOLD)
                        .stringWidth(button.getText()) + 52, 52));
                button.setFocusPainted(false);
                button.setContentAreaFilled(true);
                button.setOpaque(true);
                button.setBorder(BorderFactory.createMatteBorder(0, 0, 3, 0, UiTheme.SURFACE));
                button.addActionListener(event -> openModule(module.id()));
                navigationButtons.put(module.id(), button);
                buttons.add(button);
            }
            groupPanel.add(buttons, BorderLayout.CENTER);

            GridBagConstraints constraints = new GridBagConstraints();
            constraints.gridx = index;
            constraints.gridy = 0;
            constraints.weightx = (double) group.modules().size() / MODULES.size();
            constraints.weighty = 1;
            constraints.fill = GridBagConstraints.BOTH;
            row.add(groupPanel, constraints);
        }

        row.setPreferredSize(new Dimension(Math.max(1160, row.getPreferredSize().width), 52));
        JScrollPane navigation = new JScrollPane(row,
                JScrollPane.VERTICAL_SCROLLBAR_NEVER,
                JScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED);
        navigation.setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, UiTheme.LINE));
        navigation.getViewport().setBackground(UiTheme.SURFACE);
        navigation.getHorizontalScrollBar().setUnitIncrement(24);
        return navigation;
    }

    /**
     * 中文：构建控制中心底部说明区域。
     */
    private JPanel buildFooter() {
        JPanel footer = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 9));
        footer.setBackground(UiTheme.SURFACE);
        footer.setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, UiTheme.LINE));
        footer.add(label(airport.name(), 10, UiTheme.MUTED, true));
        JSeparator separator = new JSeparator(SwingConstants.VERTICAL);
        separator.setPreferredSize(new Dimension(1, 14));
        footer.add(separator);
        footer.add(label(text("footer.note")+" · "+airport.name()+" · "+airport.spaces().size(), 10, UiTheme.MUTED, false));
        footerClock=label("SIM "+clock.now(),10,UiTheme.MUTED,false);footer.add(footerClock);
        return footer;
    }

    /**
     * 中文：切换当前页面并更新导航按钮样式。
     */
    private void showModule(String moduleId) {
        boolean changed=!visibleModuleId.equals(moduleId);
        selectedModuleId = moduleId;
        pageLayout.show(pages, moduleId);
        if(changed){visibleModuleId=moduleId;((CardHost)pages).startTransition();}
        navigationButtons.forEach((id, button) -> styleNavigationButton(button, id.equals(moduleId)));
    }

    /** Refreshes live data before navigating to a connected console page. 中文：进入已接入页面前刷新业务快照。 */
    private void openModule(String moduleId) {
        selectedModuleId = moduleId;
        if ("fees".equals(moduleId)) { settlementPanel.refreshData(); showModule(moduleId); return; }
        if ("users".equals(moduleId)) { membershipPanel.refreshData(); showModule(moduleId); return; }
        if ("logs".equals(moduleId)) { statisticsPanel.refreshData(); showModule(moduleId); return; }
        if (List.of("dashboard", "spaces", "devices", "simulation", "security", "vehicles", "logs").contains(moduleId)) {
            refreshPage(moduleId);
        } else {
            showModule(moduleId);
        }
    }

    /**
     * 中文：刷新业务快照并重建仪表盘页面。
     */
    private void refreshLivePage() {
        // Background business operations may own the core lock; never wait for them on the EDT.
        if (settlementPanel != null && settlementPanel.busy || membershipPanel != null && membershipPanel.busy) return;
        snapshot = service.getDashboardSnapshot();
        List<ScenarioSimulator.VehicleTrip> trips = simulator.activeTrips();
        List<ParkingSession> sessions=service.getActiveSessions();
        boolean sessionsChanged=!lastSessions.equals(sessions);
        boolean spacesChanged = !lastSpaces.equals(snapshot.spaces());
        boolean tripsChanged = !lastTrips.equals(trips);
        boolean incidentsChanged = !lastIncidents.equals(snapshot.recentIncidents());
        List<DeviceSnapshot> equipment=devices.queryDevices();
        boolean devicesChanged=!equipment.equals(lastDevices);
        if(footerClock!=null)footerClock.setText("SIM "+java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
                .withZone(java.time.ZoneId.systemDefault()).format(clock.now()));
        switch (selectedModuleId) {
            case "simulation" -> {
                if (simulationStatusLabel != null) simulationStatusLabel.setText(simulationStatusText());
                if(tripsChanged)refreshSimulationActivity();
            }
            case "spaces" -> {
                if (spacesChanged) {
                    spaceZoneButtons.removeAll();
                    snapshot.zones().forEach(zone -> spaceZoneButtons.add(spaceZoneCard(zone)));
                    spaceZoneButtons.revalidate();spaceZoneButtons.repaint();
                }
                if (spacesChanged) {
                    spaceInventory.update(snapshot);
                    updateOccupancyTable();
                }
            }
            case "vehicles" -> {
                if (tripsChanged||spacesChanged||sessionsChanged) {
                    replaceData(vehicleMetrics, buildVehicleMetrics(trips));
                    replaceData(vehicleList, buildVehicleTripList(trips));
                }
            }
            case "security" -> {
                if (incidentsChanged) {replaceData(securityMetrics, buildSecurityMetrics());replaceData(securityList, buildSecurityAlerts());}
            }
            case "dashboard" -> {
                if(spacesChanged||tripsChanged||incidentsChanged||devicesChanged||sessionsChanged){
                    replaceData(dashboardMetrics,buildMetrics());replaceData(dashboardOperations,buildOperationsPanels());
                    dashboardMap.update(snapshot,trips,equipment);
                }
                if(dashboardClockLabel!=null)dashboardClockLabel.setText(simulationStatusText());
            }
            case "devices" -> devicesPanel.refresh();
            case "logs" -> { if (++refreshCount % 10 == 0) statisticsPanel.refreshData(); }
            case "fees" -> { if (++refreshCount % 10 == 0) settlementPanel.refreshData(); }
            case "users" -> { if (++refreshCount % 10 == 0) membershipPanel.refreshData(); }
            case "backup" -> { if (recoveryPanel != null) recoveryPanel.refreshStatus(); }
            default -> { }
        }
        lastDevices=equipment;lastSessions=sessions;
        lastSpaces = snapshot.spaces();
        lastTrips = trips;
        lastIncidents = snapshot.recentIncidents();
    }

    /** Replaces only live data, preserving input controls and scroll. 中文：只替换动态数据，保留输入与滚动位置。 */
    private void replaceData(JPanel host, JPanel data) {
        host.removeAll();
        host.add(data, BorderLayout.CENTER);
        host.setMaximumSize(new Dimension(Integer.MAX_VALUE, data.getPreferredSize().height));
        host.revalidate();
        host.repaint();
    }

    /** Wraps an independently refreshed data region. 中文：包装可独立更新的数据区域。 */
    private JPanel dataHost(JPanel data) {
        JPanel host = new JPanel(new BorderLayout());
        host.setOpaque(false);
        host.setAlignmentX(LEFT_ALIGNMENT);
        host.add(data, BorderLayout.CENTER);
        host.setMaximumSize(new Dimension(Integer.MAX_VALUE, data.getPreferredSize().height));
        return host;
    }

    /** Rebuilds one data page and synchronizes navigation selection. 中文：刷新指定数据页面并同步导航选中样式。 */
    private void refreshPage(String moduleId) {
        java.awt.Point position = contentScroll == null ? new java.awt.Point() : contentScroll.getViewport().getViewPosition();
        snapshot = service.getDashboardSnapshot();
        Module module = MODULES.stream().filter(item -> item.id().equals(moduleId)).findFirst().orElseThrow();
        int index = MODULES.indexOf(module);
        pages.remove(index);
        pages.add(buildModulePage(module), module.id(), index);
        showModule(selectedModuleId);
        pages.revalidate();
        pages.repaint();
        if (contentScroll != null) javax.swing.SwingUtilities.invokeLater(() -> contentScroll.getViewport().setViewPosition(position));
    }

    /**
     * 中文：根据按钮选中状态应用对应颜色和边框。
     */
    private void styleNavigationButton(JButton button, boolean selected) {
        button.setBackground(selected ? new Color(246, 249, 255) : UiTheme.SURFACE);
        button.setForeground(selected ? UiTheme.BLUE : UiTheme.MUTED);
        button.setBorder(BorderFactory.createMatteBorder(
                0, 0, 3, 0, selected ? UiTheme.BLUE : UiTheme.SURFACE));
    }

    /**
     * 中文：组合页面标题、指标卡片和运营面板。
     */
    private JPanel buildDashboard(Module module) {
        JPanel page = pageContainer();
        page.setLayout(new BoxLayout(page, BoxLayout.Y_AXIS));
        page.add(buildPageHeading(module));
        page.add(Box.createVerticalStrut(18));
        dashboardMetrics=dataHost(buildMetrics());page.add(dashboardMetrics);
        page.add(Box.createVerticalStrut(14));
        page.add(buildTopologyPanel());
        page.add(Box.createVerticalStrut(14));
        dashboardOperations=dataHost(buildOperationsPanels());page.add(dashboardOperations);
        return page;
    }

    /** Builds the airport-wide topology and simulation toolbar. 中文：构建机场总平面图和仿真快捷控制栏。 */
    private JPanel buildTopologyPanel() {
        JPanel panel = new JPanel(new BorderLayout(0,10));panel.setOpaque(false);panel.setAlignmentX(LEFT_ALIGNMENT);
        dashboardMap=createMap(dashboardMapState);
        panel.add(dashboardMap, BorderLayout.CENTER);
        JPanel controls = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 8));
        controls.setOpaque(false);
        JLabel scene = label(airport.id()+" · "+simulationStatusText(),
                10, simulator.isRunning() ? UiTheme.GREEN : UiTheme.MUTED, true);
        dashboardClockLabel=scene;controls.add(scene);
        controls.add(Box.createHorizontalStrut(10));
        JButton start = new UiButton(text("action.start"));
        JButton pause = new UiButton(text("action.pause"));
        JButton step = new UiButton(text("action.step"));
        JButton vehicle = new UiButton(text("nav.vehicles"));
        styleActionButton(start, UiTheme.GREEN);
        styleActionButton(pause, UiTheme.AMBER);
        styleActionButton(step, UiTheme.CYAN);
        styleActionButton(vehicle, UiTheme.BLUE);
        start.addActionListener(event -> { simulator.start(); refreshPage("dashboard"); });
        pause.addActionListener(event -> { simulator.pause(); refreshPage("dashboard"); });
        step.addActionListener(event -> { simulator.step(); refreshPage("dashboard"); });
        vehicle.addActionListener(event -> openModule("vehicles"));
        controls.add(start);
        controls.add(pause);
        controls.add(step);
        controls.add(vehicle);
        JButton spawn=new UiButton(text("dashboard.spawn"));spawn.addActionListener(event->{simulator.startScenario(SimulationSettings.Anomaly.NONE);refreshPage("dashboard");});controls.add(spawn);
        JButton inject=new UiButton(text("dashboard.inject"));inject.addActionListener(event->{
            JComboBox<SimulationSettings.Anomaly> choices=new JComboBox<>(java.util.Arrays.stream(SimulationSettings.Anomaly.values()).filter(a->a!=SimulationSettings.Anomaly.NONE).toArray(SimulationSettings.Anomaly[]::new));
            choices.setRenderer((list,item,index,selected,focus)->new javax.swing.DefaultListCellRenderer().getListCellRendererComponent(list,anomalyText(item),index,selected,focus));
            if(javax.swing.JOptionPane.showConfirmDialog(this,choices,text("dashboard.inject"),javax.swing.JOptionPane.OK_CANCEL_OPTION)==javax.swing.JOptionPane.OK_OPTION)
                simulator.startScenario((SimulationSettings.Anomaly)choices.getSelectedItem());refreshPage("dashboard");});controls.add(inject);
        JComboBox<Integer> rate=simulationSpeedSelector(simulator.settings().timeMultiplier());
        rate.setToolTipText(text("sim.time"));rate.addActionListener(event->{var current=simulator.settings();simulator.configure(new SimulationSettings(current.maxConcurrentVehicles(),current.arrivalIntervalSeconds(),
                current.parkingDurationMinutes(),current.travelDurationMinutes(),(Integer)rate.getSelectedItem(),current.zoneWeights(),current.anomalyPercent(),current.anomaly()));});controls.add(rate);
        JPanel bottom=new JPanel(new BorderLayout());bottom.setOpaque(false);bottom.add(scene,BorderLayout.NORTH);bottom.add(controls,BorderLayout.CENTER);
        panel.add(bottom, BorderLayout.SOUTH);
        panel.setMaximumSize(new Dimension(Integer.MAX_VALUE, 760));
        return panel;
    }

    /** Builds zone cards that navigate directly to the selected zone map. 中文：构建可跳转到车位地图的分区概况卡片。 */
    private JPanel buildZoneMapLinks() {
        JPanel panel = panelColumn();
        panel.add(panelHeading(text("map.preview"), text("map.preview.note")));
        panel.add(Box.createVerticalStrut(12));
        JPanel zones = new JPanel(new GridLayout(1, Math.max(1, snapshot.zones().size()), 10, 0));
        zones.setOpaque(false);
        for (ZoneSnapshot zone : snapshot.zones()) {
            JButton button = new UiButton(text("zone.prefix") + zone.zoneId() + " · " + text("map.hall") + " "
                    + hallLabel(zone.zoneId()) + " · " + zone.occupancyPercent() + "%");
            styleActionButton(button, UiTheme.BLUE);
            button.addActionListener(event -> {
                openSpaceZone(zone.zoneId());
            });
            zones.add(button);
        }
        panel.add(zones);
        fitHeight(panel);
        return panel;
    }

    /** Builds full-width reference-style zone cards and compact aisle inventory.
     * 中文：构建铺满内容宽度的分区卡片与 HTML 风格紧凑车位清单。
     */
    private JPanel buildSpacesPage(Module module) {
        JPanel page=pageContainer();page.setLayout(new BoxLayout(page,BoxLayout.Y_AXIS));
        JPanel heading=new JPanel(new BorderLayout(12,0));heading.setOpaque(false);heading.setAlignmentX(LEFT_ALIGNMENT);
        heading.add(buildPageHeading(module),BorderLayout.CENTER);
        JButton topology=new UiButton(text("inventory.topology"));topology.setIcon(new UiIcon("dashboard",15));
        topology.addActionListener(e->{openModule("dashboard");dashboardMap.showZone(selectedZoneId);});
        JPanel headingActions=new JPanel(new FlowLayout(FlowLayout.RIGHT,0,12));headingActions.setOpaque(false);headingActions.add(topology);heading.add(headingActions,BorderLayout.EAST);
        fitHeight(heading);page.add(heading);page.add(Box.createVerticalStrut(16));
        spaceZoneButtons=new JPanel(new GridLayout(0,3,13,13)){
            /** Adapts the card columns to the available page width. 中文：按页面可用宽度调整分区卡片列数。 */
            @Override public Dimension getPreferredSize(){int width=ControlCenterView.this.getWidth()>0?ControlCenterView.this.getWidth()-92:1240;
                int columns=Math.max(1,Math.min(getComponentCount(),width/280));((GridLayout)getLayout()).setColumns(columns);
                int rows=(getComponentCount()+columns-1)/columns;return new Dimension(1100,rows==0?0:rows*148+(rows-1)*13);}
            /** Keeps cards full width and content height. 中文：保持卡片铺满宽度且不纵向拉伸。 */
            @Override public Dimension getMaximumSize(){return new Dimension(Integer.MAX_VALUE,getPreferredSize().height);}
            /** Applies the same column rule when the panel receives its bounds. 中文：获得实际尺寸时应用相同列数规则。 */
            @Override public void doLayout(){((GridLayout)getLayout()).setColumns(Math.max(1,Math.min(getComponentCount(),getWidth()/280)));super.doLayout();}
        };spaceZoneButtons.setOpaque(false);spaceZoneButtons.setAlignmentX(LEFT_ALIGNMENT);
        snapshot.zones().forEach(zone->spaceZoneButtons.add(spaceZoneCard(zone)));page.add(spaceZoneButtons);page.add(Box.createVerticalStrut(14));
        page.add(panelHeading(bilingual("分组占用率", "Occupancy by Space Category"),
                bilingual("按分区和车位类别汇总，已预留计入使用量。",
                        "Grouped by zone and space category. Reservations count as used.")));
        occupancyTable = new OperationsTable(
                bilingual("分区", "Zone"), bilingual("车位类别", "Category"), bilingual("已使用", "Used"),
                bilingual("总数", "Capacity"), bilingual("可用", "Available"), bilingual("占用率", "Occupancy"));
        updateOccupancyTable();
        page.add(occupancyTable);
        page.add(Box.createVerticalStrut(14));
        JPanel card=panelColumn();card.setName("space-inventory-card");
        JPanel title=panelHeading(zoneName(selectedZoneId)+" · "+text("inventory.title"),text("inventory.note"));
        JPanel filters=new JPanel(new FlowLayout(FlowLayout.RIGHT,8,0));filters.setOpaque(false);
        JTextField search=new JTextField(spaceSearchDraft,13){
            /** Shows the reference search hint without inserting a fake query. 中文：显示搜索提示但不将其作为查询内容。 */
            @Override protected void paintComponent(java.awt.Graphics graphics){super.paintComponent(graphics);if(getText().isEmpty()&&!hasFocus()){
                graphics.setColor(UiTheme.MUTED);graphics.setFont(getFont());graphics.drawString(text("map.search"),getInsets().left+2,(getHeight()+graphics.getFontMetrics().getAscent()-graphics.getFontMetrics().getDescent())/2);}}
        };search.setToolTipText(text("map.search"));search.getAccessibleContext().setAccessibleName(text("map.search"));
        search.setFont(new java.awt.Font(UiTheme.FONT_FAMILY,java.awt.Font.PLAIN,11));search.setBorder(UiTheme.cardBorder(5,8,5,8));
        JComboBox<String> status=new JComboBox<>(new String[]{"all","FREE","RESERVED","OCCUPIED","MISPARKED","OVERDUE","DISABLED"});status.setSelectedItem(spaceStatusFilter);
        status.setRenderer((list,item,index,selected,focus)->new javax.swing.DefaultListCellRenderer().getListCellRendererComponent(list,
                "all".equals(item)?text("map.filter.all"):statusText(ParkingSpaceStatus.valueOf(item)),index,selected,focus));
        JComboBox<String> feature=new JComboBox<>(new String[]{"all","accessible","charging"});feature.setSelectedItem(spaceCategoryFilter);
        feature.setRenderer((list,item,index,selected,focus)->new javax.swing.DefaultListCellRenderer().getListCellRendererComponent(list,
                text("all".equals(item)?"map.filter.any":"map.filter."+item),index,selected,focus));
        List<String> types=new ArrayList<>();types.add("all");airport.spaces().stream().map(s->s.category().name()).distinct().forEach(types::add);
        JComboBox<String> type=new JComboBox<>(types.toArray(String[]::new));type.setSelectedItem(spaceTypeFilter);
        type.setRenderer((list,item,index,selected,focus)->new javax.swing.DefaultListCellRenderer().getListCellRendererComponent(list,
                text("all".equals(item)?"inventory.allTypes":"category."+item.toLowerCase(java.util.Locale.ROOT)),index,selected,focus));
        for(JComboBox<String> input:List.of(status,type,feature)){input.setFont(new java.awt.Font(UiTheme.FONT_FAMILY,java.awt.Font.PLAIN,11));input.setBorder(UiTheme.cardBorder(3,3,3,3));}
        filters.add(search);filters.add(status);filters.add(type);filters.add(feature);
        JPanel toolbar=new JPanel(null){
            /** Reserves a second control row at smaller window sizes. 中文：窄窗口为筛选栏预留第二行。 */
            @Override public Dimension getPreferredSize(){int width=getParent()==null?1200:Math.max(1,getParent().getWidth()-38);
                return new Dimension(1100,width<title.getPreferredSize().width+filters.getPreferredSize().width+18?98:66);}
            /** Places title and filters together when they fit. 中文：宽度足够时将标题和筛选并排。 */
            @Override public void doLayout(){int filterWidth=filters.getPreferredSize().width;boolean stacked=getWidth()<title.getPreferredSize().width+filterWidth+18;
                title.setBounds(0,0,stacked?getWidth():getWidth()-filterWidth-18,52);
                filters.setBounds(stacked?0:getWidth()-filterWidth,stacked?60:10,stacked?getWidth():filterWidth,32);}
        };toolbar.setOpaque(false);toolbar.setAlignmentX(LEFT_ALIGNMENT);toolbar.add(title);toolbar.add(filters);fitHeight(toolbar);card.add(toolbar);
        spaceInventory=new SpaceInventoryPanel(airport,selectedZoneId,language,clock,inventoryState,id->service.getSpaceDetails(id).ifPresent(this::showSpaceDetails));
        spaceInventory.update(snapshot);applyInventoryFilters();card.add(spaceInventory);card.add(Box.createVerticalStrut(16));
        JPanel foot=new JPanel(new BorderLayout(12,0));foot.setOpaque(false);foot.setAlignmentX(LEFT_ALIGNMENT);foot.add(buildSpaceStatusLegend(),BorderLayout.CENTER);
        long count=airport.spaces().stream().filter(s->s.zoneId().equals(selectedZoneId)).count();
        foot.add(label(text("inventory.count").formatted(count),11,UiTheme.MUTED,false),BorderLayout.EAST);fitHeight(foot);card.add(foot);fitHeight(card);page.add(card);
        listen(search,value->{spaceSearchDraft=value;applyInventoryFilters();});
        status.addActionListener(event->{spaceStatusFilter=(String)status.getSelectedItem();applyInventoryFilters();});
        feature.addActionListener(event->{spaceCategoryFilter=(String)feature.getSelectedItem();applyInventoryFilters();});
        type.addActionListener(event->{spaceTypeFilter=(String)type.getSelectedItem();applyInventoryFilters();});
        return page;
    }

    /** Applies saved view predicates without touching business state. 中文：应用已保存的展示筛选，不修改业务状态。 */
    private void applyInventoryFilters(){spaceInventory.setFilter(spaceSearchDraft,spaceStatusFilter,spaceCategoryFilter,spaceTypeFilter);}

    /** Opens the requested configured inventory zone. 中文：打开指定的实际分区车位清单。 */
    private void openSpaceZone(String id){selectedZoneId=id;openModule("spaces");}

    /** Explains supported native map operations. 中文：说明当前原生地图支持的操作。 */
    private void showMapHelp(){javax.swing.JOptionPane.showMessageDialog(this,text("map.help.body"),text("map.help"),javax.swing.JOptionPane.INFORMATION_MESSAGE);}

    /** Creates a map using shared service data and parent-owned actions. 中文：使用共享服务资料和控制台操作创建地图。 */
    private AirportMapPanel createMap(AirportMapPanel.State state){
        AirportMapPanel map=new AirportMapPanel(airport,language,clock,state,new AirportMapPanel.Actions(
                id->service.getSpaceDetails(id).ifPresent(this::showSpaceDetails),this::showDeviceDetails,this::showTerminalDetails,this::showGateDetails,this::openSpaceZone,this::showMapHelp));
        map.update(snapshot,simulator.activeTrips(),devices.queryDevices());return map;
    }

    /** Builds a compact occupancy summary card for one parking zone. 中文：构建单个停车分区的占用概况卡片。 */
    private JPanel spaceZoneCard(ZoneSnapshot zone) {
        JPanel card = new JPanel();
        card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
        card.setBackground(selectedZoneId.equals(zone.zoneId()) ? UiTheme.BLUE_SOFT : UiTheme.SURFACE);
        card.setBorder(UiTheme.cardBorder(14, 18, 14, 18));card.setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
        JLabel title = label(zoneName(zone.zoneId()),15,selectedZoneId.equals(zone.zoneId())?UiTheme.BLUE:UiTheme.INK,true);
        JLabel halls = label(hallLabel(zone.zoneId()),10,UiTheme.MUTED,false);
        JPanel top=new JPanel(new BorderLayout(8,0));top.setOpaque(false);top.setAlignmentX(LEFT_ALIGNMENT);top.add(title,BorderLayout.CENTER);
        top.add(label(text(zone.occupancyPercent()>=90?"inventory.critical":zone.occupancyPercent()>=80?"inventory.warning":"inventory.normal"),10,
                zone.occupancyPercent()>=90?UiTheme.RED:zone.occupancyPercent()>=80?UiTheme.AMBER:UiTheme.GREEN,true),BorderLayout.EAST);fitHeight(top);
        JLabel count = label(zone.occupancyPercent()+"%   ·   "+zone.occupiedSpaces()+" / "+zone.totalSpaces(),20,UiTheme.INK,true);
        JProgressBar progress = new JProgressBar(0, 100);
        progress.setValue(zone.occupancyPercent());
        progress.setBorderPainted(false);
        progress.setStringPainted(false);
        progress.setForeground(zone.occupancyPercent() >= 90 ? UiTheme.RED
                : zone.occupancyPercent() >= 80 ? UiTheme.AMBER : UiTheme.GREEN);
        progress.setBackground(new Color(232, 238, 243));
        progress.setPreferredSize(new Dimension(100, 7));
        progress.setMaximumSize(new Dimension(Integer.MAX_VALUE, 7));
        card.add(top);card.add(Box.createVerticalStrut(3));card.add(halls);
        card.add(Box.createVerticalStrut(9));
        card.add(count);
        card.add(Box.createVerticalStrut(8));
        card.add(progress);
        card.add(Box.createVerticalStrut(9));
        List<ParkingSpace> zoneSpaces=snapshot.spaces().stream().filter(s->s.zoneId().equals(zone.zoneId())).toList();
        long free=zoneSpaces.stream().filter(s->s.status()==ParkingSpaceStatus.FREE).count(),pending=zoneSpaces.stream().filter(s->s.status()==ParkingSpaceStatus.RESERVED).count(),disabled=zoneSpaces.stream().filter(s->s.status()==ParkingSpaceStatus.DISABLED).count();
        card.add(label(text("inventory.zoneCounts").formatted(free,pending,disabled),10,UiTheme.MUTED,false));
        for(Component child:card.getComponents())if(child instanceof javax.swing.JComponent component)component.setAlignmentX(LEFT_ALIGNMENT);
        card.setPreferredSize(new Dimension(280,148));
        card.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent event) {
                openSpaceZone(zone.zoneId());
            }
        });
        return card;
    }

    /** Shows all operational space colours. 中文：显示所有车位运行状态颜色。 */
    private JPanel buildSpaceStatusLegend() {
        JPanel legend = new JPanel(new FlowLayout(FlowLayout.LEFT, 12, 4));
        legend.setOpaque(false);
        for (ParkingSpaceStatus status : ParkingSpaceStatus.values()) {
            JPanel item = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 0));
            item.setOpaque(false);
            JPanel swatch = new JPanel();
            swatch.setBackground(spaceStatusColor(status));
            swatch.setBorder(BorderFactory.createLineBorder(new Color(195, 206, 219)));
            swatch.setPreferredSize(new Dimension(12, 12));
            item.add(swatch);
            item.add(label(statusText(status), 10, UiTheme.MUTED, false));
            legend.add(item);
        }
        legend.setAlignmentX(LEFT_ALIGNMENT);
        return legend;
    }

    /** Maps a space state to the color used by its tile and legend. 中文：返回车位状态对应的显示颜色。 */
    private Color spaceStatusColor(ParkingSpaceStatus status) {
        return switch (status) {
            case FREE -> new Color(232, 237, 243);
            case RESERVED -> new Color(181, 239, 215);
            case OCCUPIED -> new Color(151, 224, 192);
            case MISPARKED -> new Color(249, 185, 193);
            case OVERDUE -> new Color(248, 210, 155);
            case DISABLED -> new Color(79, 94, 112);
        };
    }

    /** Reads the core-owned operational status. 中文：读取核心维护的运行状态。 */
    private ParkingSpaceStatus displayStatus(ParkingSpace space) {
        return space.status();
    }

    /** Formats the simulation status row. 中文：生成仿真状态、活动车辆数和模拟时钟文案。 */
    private String simulationStatusText() {
        String state = simulator.isRunning() ? text("sim.running") : text("sim.paused");
        return state + " · " + simulator.activeVehicleCount() + " · " + clock.now();
    }

    /** Shows space attributes and offers manual disable or recovery. 中文：显示车位状态详情及停用/恢复操作。 */
    private void showSpaceDetails(ParkingSpace space) {
        ParkingSession session=service.getActiveSessions().stream().filter(visit->
                (space.id().equals(visit.actualSpaceId())&&visit.leftSpaceAt()==null)
                ||(space.id().equals(visit.assignedSpaceId())&&visit.parkedAt()==null)).findFirst().orElse(null);
        var definition=airport.space(space.id());
        String details=text("detail.zone")+": "+zoneName(space.zoneId())+"\n"
                +text("layout.aisle")+": "+(definition==null?"—":definition.aisleCode())+"\n"
                +text("detail.category")+": "+categoryText(space)+"\n"
                +text("detail.status")+": "+statusText(space.status())+"\n"
                +text("detail.accessible")+": "+text(space.accessible()?"common.yes":"common.no")+"\n"
                +text("detail.charging")+": "+text(space.charging()?"common.yes":"common.no")+"\n"
                +text("layout.longstay")+": "+text(definition!=null&&definition.longStay()?"common.yes":"common.no")
                +(session==null?"":"\n\n"+sessionDetails(session));
        Object[] actions = space.status() == ParkingSpaceStatus.DISABLED
                ? new Object[]{text("action.enable"), text("action.close")}
                : space.status() == ParkingSpaceStatus.FREE
                        ? new Object[]{text("action.disable"), text("action.close")}
                        : new Object[]{text("action.close")};
        int chosen = javax.swing.JOptionPane.showOptionDialog(this, details, space.id(),
                javax.swing.JOptionPane.DEFAULT_OPTION, javax.swing.JOptionPane.INFORMATION_MESSAGE,
                null, actions, actions[0]);
        if (space.status() == ParkingSpaceStatus.DISABLED && chosen == 0) {
            boolean cameraHealthy=service.selfTestDevice("CAM-" + space.id());
            boolean sensorHealthy=service.selfTestDevice("SNR-" + space.id());
            if (!cameraHealthy || !sensorHealthy) {
                javax.swing.JOptionPane.showMessageDialog(this, text("device.recoverFirst"));
                return;
            }
            try { service.setSpaceEnabled(space.id(), true); }
            catch (IllegalStateException failure) {
                javax.swing.JOptionPane.showMessageDialog(this, failure.getMessage());
                return;
            }
            refreshLivePage();
        } else if (space.status() == ParkingSpaceStatus.FREE && chosen == 0) {
            service.setSpaceEnabled(space.id(), false);
            refreshLivePage();
        }
    }

    /** Builds complete business-session details from the service source. 中文：从业务服务资料构建完整会话详情。 */
    private String sessionDetails(ParkingSession session){
        var entry=session.entry();
        return text("detail.plate")+": "+entry.plate()+"\n"+text("vehicle.category")+": "+text("vehicle.category."+entry.userCategory().name().toLowerCase(java.util.Locale.ROOT))+"\n"
                +text("detail.subscription")+": "+displayBusinessValue(entry.subscriptionId())+"\n"
                +text("detail.flight")+": "+displayBusinessValue(entry.flightNumber())+"\n"
                +text("detail.terminal")+": "+terminalName(entry.terminalId())+"\n"
                +text("detail.airline")+": "+displayBusinessValue(entry.airline())+"\n"
                +text("vehicle.assigned")+": "+session.assignedSpaceId()+"\n"
                +text("vehicle.actual")+": "+displayBusinessValue(session.actualSpaceId())+"\n"
                +text("vehicle.entered")+": "+formatTime(session.enteredAt())+"\n"
                +text("vehicle.parkedAt")+": "+formatTime(session.parkedAt())+"\n"
                +text("vehicle.leftAt")+": "+formatTime(session.leftSpaceAt())+"\n"
                +text("vehicle.elapsed")+": "+(session.parkedAt()==null?"—":session.parkingDurationUntil(clock.now()).toMinutes()+" "+text("common.minutes"));
    }
    /** Formats a known event instant in the local UI zone. 中文：按本地时区格式化已发生事件。 */
    private String formatTime(java.time.Instant instant){return instant==null?"—":java.time.format.DateTimeFormatter.ofPattern("MM-dd HH:mm:ss").withZone(java.time.ZoneId.systemDefault()).format(instant);}
    /** Shows an individual device without losing the current map viewport. 中文：保持地图视口，显示单设备详情。 */
    private void showDeviceDetails(String id){
        var device=devices.queryDevices().stream().filter(d->d.id().equals(id)).findFirst().orElse(null);if(device==null)return;
        String detail=id+"\n"+text("device.kind."+device.kind().name().toLowerCase(java.util.Locale.ROOT))+"\n"
                +text(device.online()?"device.health.online":"device.health.offline")+"\n"+displayBusinessValue(device.spaceId()==null?device.gateId():device.spaceId())+"\n"
                +text("device.event."+device.lastEvent().toLowerCase(java.util.Locale.ROOT))+" · "+formatTime(device.lastEventAt());
        Object[] actions={text("device.action.selfTest"),text("device.action.restart"),text("action.close")};
        int choice=javax.swing.JOptionPane.showOptionDialog(this,detail,id,javax.swing.JOptionPane.DEFAULT_OPTION,javax.swing.JOptionPane.INFORMATION_MESSAGE,null,actions,actions[2]);
        if(choice==0)javax.swing.JOptionPane.showMessageDialog(this,text(service.selfTestDevice(id)?"device.test.pass":"device.test.fail"));
        if(choice==1){devices.restartDevice(id);service.selfTestDevice(id);javax.swing.JOptionPane.showMessageDialog(this,text("device.test.pass"));}
        refreshLivePage();
    }
    /** Displays configured destination relationships. 中文：显示配置的目的地服务关系。 */
    private void showTerminalDetails(String id){
        var related=airport.zones().stream().filter(z->z.terminalIds().contains(id)).toList();
        JPanel form=new JPanel(new BorderLayout(0,10));form.add(new JLabel(terminalName(id)+" · "+related.size()+" "+text("map.zones")),BorderLayout.NORTH);
        JComboBox<String> zone=new JComboBox<>(related.stream().map(AirportLayout.Zone::id).toArray(String[]::new));
        zone.setRenderer((list,value,index,selected,focus)->new javax.swing.DefaultListCellRenderer().getListCellRendererComponent(list,zoneName(value),index,selected,focus));form.add(zone,BorderLayout.CENTER);
        Object[] actions=related.isEmpty()?new Object[]{text("action.close")}:new Object[]{text("map.openZone"),text("action.close")};
        int choice=javax.swing.JOptionPane.showOptionDialog(this,form,terminalName(id),javax.swing.JOptionPane.DEFAULT_OPTION,javax.swing.JOptionPane.INFORMATION_MESSAGE,null,actions,actions[actions.length-1]);
        if(choice==0&&!related.isEmpty()){selectedZoneId=(String)zone.getSelectedItem();dashboardMap.showZone(selectedZoneId);}
    }
    /** Shows gate direction, health and real barrier state. 中文：显示闸口方向、健康与真实闸杆状态。 */
    private void showGateDetails(String id){
        var gate=airport.gates().stream().filter(g->g.id().equals(id)).findFirst().orElse(null);if(gate==null)return;
        String details=gate.name()+"\n"+text("gate.type."+gate.type().name().toLowerCase(java.util.Locale.ROOT))+"\n"
                +text(devices.isGateOpen(id)?"device.gate.open":"device.gate.closed");
        int choice=javax.swing.JOptionPane.showOptionDialog(this,details,id,javax.swing.JOptionPane.DEFAULT_OPTION,javax.swing.JOptionPane.INFORMATION_MESSAGE,null,
                new Object[]{text("device.open"),text("action.close")},text("action.close"));
        if(choice==0)devices.setGateOpen(id,true);refreshLivePage();
    }

    /** Builds gate, camera, sensor, and payment-device controls. 中文：构建闸机、摄像头、传感器和支付设备面板。 */
    private JPanel buildDevicesPage(Module module) {
        devicesPanel=new DevicesPanel(service,devices,clock,language,devicesState,
                id->service.getSpaceDetails(id).ifPresent(this::showSpaceDetails));
        return devicesPanel;
    }

    /** Builds editable traffic and time controls. 中文：构建可编辑的车辆流、停留时长、分区比例和异常参数。 */
    private JPanel buildSimulationPage(Module module) {
        JPanel page = pageContainer();
        page.setLayout(new BoxLayout(page, BoxLayout.Y_AXIS));
        page.add(buildPageHeading(module));
        page.add(Box.createVerticalStrut(16));
        JButton editLayout = new UiButton(text("layout.title"));
        editLayout.addActionListener(event -> openLayoutEditor());
        page.add(editLayout);
        page.add(Box.createVerticalStrut(12));
        SimulationSettings settings = simulationDraft == null ? simulator.settings() : simulationDraft;
        JPanel controls = panelColumn();
        controls.add(panelHeading(text("sim.controls"), text("sim.controls.note")));
        controls.add(Box.createVerticalStrut(14));
        JSpinner concurrent = spinner(settings.maxConcurrentVehicles(), 1, 100, 1);
        JSpinner arrival = spinner(settings.arrivalIntervalSeconds(), 1, 3600, 1);
        JSpinner stay = spinner(settings.parkingDurationMinutes(), 1, 10080, 5);
        JSpinner drive = spinner(settings.travelDurationMinutes(), 1, 120, 1);
        Map<String,JSpinner> zoneWeights=new java.util.LinkedHashMap<>();
        airport.zones().forEach(zone->zoneWeights.put(zone.id(),spinner(settings.zoneWeights().getOrDefault(zone.id(),0),0,100,1)));
        JSpinner anomalyRate = spinner(settings.anomalyPercent(), 0, 100, 5);
        JComboBox<Integer> multiplier = simulationSpeedSelector(settings.timeMultiplier());
        JComboBox<SimulationSettings.Anomaly> anomaly = new JComboBox<>(SimulationSettings.Anomaly.values());
        anomaly.setRenderer((list, item, index, selected, focus) ->
                new javax.swing.DefaultListCellRenderer().getListCellRendererComponent(
                        list, anomalyText(item), index, selected, focus));
        anomaly.setSelectedItem(settings.anomaly());
        Runnable preserveDraft = () -> simulationDraft = new SimulationSettings(value(concurrent), value(arrival),
                value(stay), value(drive), (Integer) multiplier.getSelectedItem(), readWeights(zoneWeights), value(anomalyRate), (SimulationSettings.Anomaly) anomaly.getSelectedItem());
        for (JSpinner input : java.util.stream.Stream.concat(List.of(concurrent,arrival,stay,drive,anomalyRate).stream(),zoneWeights.values().stream()).toList()) {
            input.addChangeListener(event -> preserveDraft.run());
        }
        multiplier.addActionListener(event -> preserveDraft.run());
        anomaly.addActionListener(event -> preserveDraft.run());
        JPanel form = new JPanel(new GridLayout(0, 2, 12, 8));
        form.setOpaque(false);
        addSetting(form, text("sim.concurrent"), concurrent);
        addSetting(form, text("sim.arrival"), arrival);
        addSetting(form, text("sim.stay"), stay);
        addSetting(form, text("sim.travel"), drive);
        addSetting(form, text("sim.time"), multiplier);
        addSetting(form, text("sim.anomaly"), anomaly);
        addSetting(form, text("sim.anomalyRate"), anomalyRate);
        zoneWeights.forEach((id,input)->addSetting(form,text("sim.zone.weight").formatted(zoneName(id)),input));
        controls.add(form);
        controls.add(Box.createVerticalStrut(14));
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        buttons.setOpaque(false);
        JButton apply = new UiButton(text("action.apply"));
        JButton start = new UiButton(text("action.start"));
        JButton pause = new UiButton(text("action.pause"));
        JButton step = new UiButton(text("action.step"));
        styleActionButton(apply, UiTheme.BLUE);
        styleActionButton(start, UiTheme.GREEN);
        styleActionButton(pause, UiTheme.AMBER);
        styleActionButton(step, UiTheme.CYAN);
        apply.addActionListener(event -> {
            simulator.configure(new SimulationSettings(value(concurrent), value(arrival), value(stay), value(drive),
                    (Integer) multiplier.getSelectedItem(), readWeights(zoneWeights),
                    value(anomalyRate), (SimulationSettings.Anomaly) anomaly.getSelectedItem()));
            refreshPage("simulation");
        });
        start.addActionListener(event -> {
            simulator.configure(new SimulationSettings(value(concurrent), value(arrival), value(stay), value(drive),
                    (Integer) multiplier.getSelectedItem(), readWeights(zoneWeights),
                    value(anomalyRate), (SimulationSettings.Anomaly) anomaly.getSelectedItem()));
            simulator.start();
            refreshPage("simulation");
        });
        pause.addActionListener(event -> { simulator.pause(); refreshPage("simulation"); });
        step.addActionListener(event -> { simulator.step(); refreshPage("simulation"); });
        buttons.add(apply);
        buttons.add(start);
        buttons.add(pause);
        buttons.add(step);
        controls.add(buttons);
        controls.add(Box.createVerticalStrut(12));
        simulationStatusLabel = label(simulationStatusText(), 11, UiTheme.MUTED, false);
        controls.add(simulationStatusLabel);
        fitHeight(controls);
        page.add(controls);
        javax.swing.JCheckBox monthlyDebit = new javax.swing.JCheckBox(language == UiLanguage.CHINESE ? "员工月结模拟扣款成功（取消则失败）" : "Approve simulated employee monthly debit (unchecked: decline)", devices.monthlyDebitApproved());
        monthlyDebit.setName("simulation.monthlyDebit"); monthlyDebit.setOpaque(false);
        monthlyDebit.addActionListener(event -> devices.setMonthlyDebitApproved(monthlyDebit.isSelected()));
        page.add(monthlyDebit);
        page.add(Box.createVerticalStrut(14));
        simulationActivityPanel = buildSimulationActivity();
        page.add(simulationActivityPanel);
        page.add(Box.createVerticalStrut(14));
        page.add(buildDemoFlightForm());
        page.add(Box.createVerticalStrut(14));
        page.add(buildTrafficPresets());
        page.add(Box.createVerticalStrut(14));
        JPanel presets = panelColumn();
        presets.add(panelHeading(text("sim.presets"), text("sim.presets.note")));
        JPanel presetButtons = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 8));
        presetButtons.setOpaque(false);
        for (SimulationSettings.Anomaly type : SimulationSettings.Anomaly.values()) {
            JButton inject = new UiButton(anomalyText(type));
            styleActionButton(inject, type == SimulationSettings.Anomaly.NONE ? UiTheme.GREEN : UiTheme.AMBER);
            inject.addActionListener(event -> {
                simulationDraft = null;
                if (!simulator.startScenario(type)) {
                    javax.swing.JOptionPane.showMessageDialog(this, text("sim.scenario.noSpace"),
                            text("sim.presets"), javax.swing.JOptionPane.WARNING_MESSAGE);
                }
                refreshPage("simulation");
            });
            presetButtons.add(inject);
        }
        presets.add(presetButtons);
        fitHeight(presets);
        page.add(presets);
        return page;
    }

    /** Creates a localized speed selector while keeping integer multipliers as model values.
     * 中文：创建本地化倍速选择器，同时保留整数倍率作为模型值。
     */
    private JComboBox<Integer> simulationSpeedSelector(int selectedMultiplier) {
        JComboBox<Integer> selector = new JComboBox<>(new Integer[]{1, 4, 12});
        selector.setRenderer((list, item, index, selected, focus) ->
                new javax.swing.DefaultListCellRenderer().getListCellRendererComponent(
                        list, simulationSpeedText(item), index, selected, focus));
        selector.setPrototypeDisplayValue(12);
        selector.setSelectedItem(selectedMultiplier);
        return selector;
    }

    /** Returns the localized label for a supported simulation multiplier.
     * 中文：返回支持的仿真倍率对应的本地化说明。
     */
    private String simulationSpeedText(Integer multiplier) {
        if (multiplier == null) return "";
        return text(switch (multiplier) {
            case 1 -> "sim.speed.realtime";
            case 4 -> "sim.speed.accelerated";
            case 12 -> "sim.speed.fastForward";
            default -> multiplier + "×";
        });
    }

    /** Shows live scenario trips and their selected target zone. 中文：展示演练期间的活动车辆和分区目标。 */
    private JPanel buildSimulationActivity() {
        JPanel panel = panelColumn();
        List<ScenarioSimulator.VehicleTrip> trips = simulator.activeTrips();
        panel.add(panelHeading(text("sim.activity"), text("sim.activity.note")));
        panel.add(Box.createVerticalStrut(8));
        if (trips.isEmpty()) {
            panel.add(label(text("sim.activity.empty"), 11, UiTheme.MUTED, false));
        } else {
            JPanel rows = new JPanel(new GridLayout(0, 6, 8, 6));
            rows.setOpaque(false);
            for (String key : List.of("vehicle.plate", "sim.preferredZone", "vehicle.assigned",
                    "sim.travel.estimate", "vehicle.state", "vehicle.flightInfo")) {
                rows.add(label(text(key), 10, UiTheme.MUTED, true));
            }
            for (ScenarioSimulator.VehicleTrip trip : trips) {
                rows.add(label(trip.plate(), 11, UiTheme.INK, true));
                rows.add(label(displayZone(trip.preferredZoneId()), 11, UiTheme.BLUE, true));
                rows.add(label(trip.actualSpaceId() == null ? trip.assignedSpaceId() : trip.actualSpaceId(),
                        11, UiTheme.INK, true));
                rows.add(label(scenarioTravelInfo(trip), 11, UiTheme.MUTED, false));
                rows.add(label(vehicleTripState(trip), 11, UiTheme.MUTED, false));
                rows.add(label(vehicleFlightInfo(trip), 11, UiTheme.MUTED, false));
            }
            panel.add(rows);
        }
        fitHeight(panel);
        return panel;
    }

    /** Formats estimated entry and exit travel times for a simulated vehicle. 中文：格式化模拟车辆的入场和出场预计用时。 */
    private String scenarioTravelInfo(ScenarioSimulator.VehicleTrip trip) {
        if (trip.entryTravelMinutes() == 0 && trip.exitTravelMinutes() == 0) return "—";
        String exit = trip.exitTravelMinutes() == 0
                ? "—" : text("sim.travel.minutes").formatted(trip.exitTravelMinutes());
        return text("sim.travel.estimate.value").formatted(trip.entryTravelMinutes(), exit);
    }

    /** Refreshes only the live vehicle section and preserves editable controls. 中文：只刷新活动车辆区，保留参数表单。 */
    private void refreshSimulationActivity() {
        if (simulationActivityPanel == null || simulationActivityPanel.getParent() == null) return;
        JPanel parent = (JPanel) simulationActivityPanel.getParent();
        int index = parent.getComponentZOrder(simulationActivityPanel);
        parent.remove(simulationActivityPanel);
        simulationActivityPanel = buildSimulationActivity();
        parent.add(simulationActivityPanel, index);
        parent.revalidate();
        parent.repaint();
    }

    /** Converts an internal zone id to the localized console label. 中文：本地化显示分区编号。 */
    private String displayZone(String zoneId) {
        return zoneId == null ? "—" : zoneName(zoneId);
    }

    /** Builds an editable flight profile for automatically generated vehicles. 中文：构建自动仿真航班资料编辑表单。 */
    private JPanel buildDemoFlightForm() {
        JPanel panel = panelColumn();
        panel.add(panelHeading(text("sim.flight.title"), text("sim.flight.note")));
        panel.add(Box.createVerticalStrut(10));
        JTextField flightNumber = new JTextField(demoFlightNumberDraft);
        JTextField airline = new JTextField(demoFlightAirlineDraft);
        JComboBox<String> terminal = terminalSelector();
        terminal.setSelectedItem(demoFlightTerminalDraft);
        listen(flightNumber, value -> demoFlightNumberDraft = value);
        listen(airline, value -> demoFlightAirlineDraft = value);
        terminal.addActionListener(event -> demoFlightTerminalDraft = (String) terminal.getSelectedItem());

        JPanel fields = new JPanel(new GridLayout(0, 2, 12, 8));
        fields.setOpaque(false);
        addSetting(fields, text("sim.flight.number"), flightNumber);
        addSetting(fields, text("sim.flight.terminal"), terminal);
        addSetting(fields, text("sim.flight.airline"), airline);
        panel.add(fields);

        JButton apply = new UiButton(text("sim.flight.apply"));
        styleActionButton(apply, UiTheme.BLUE);
        apply.addActionListener(event -> applyDemoFlight(flightNumber, terminal, airline));
        panel.add(Box.createVerticalStrut(10));
        panel.add(apply);
        fitHeight(panel);
        return panel;
    }

    private void applyDemoFlight(JTextField flightNumber, JComboBox<String> terminal, JTextField airline) {
        String flightValue = flightNumber.getText().trim();
        String airlineValue = airline.getText().trim();
        if (flightValue.isEmpty() || airlineValue.isEmpty() || terminal.getSelectedItem() == null) {
            javax.swing.JOptionPane.showMessageDialog(this, text("sim.flight.required"),
                    text("sim.flight.title"), javax.swing.JOptionPane.WARNING_MESSAGE);
            return;
        }
        try {
            ScenarioSimulator.DemoFlight configured = new ScenarioSimulator.DemoFlight(
                    flightValue, (String) terminal.getSelectedItem(), airlineValue);
            simulator.configureDemoFlight(configured);
            demoFlightNumberDraft = configured.flightNumber();
            demoFlightTerminalDraft = configured.terminalId();
            demoFlightAirlineDraft = configured.airline();
            refreshPage("simulation");
        } catch (IllegalArgumentException invalidFlight) {
            javax.swing.JOptionPane.showMessageDialog(this, text("sim.flight.required"),
                    text("sim.flight.title"), javax.swing.JOptionPane.WARNING_MESSAGE);
        }
    }

    /** Builds one-click normal and rush-hour traffic scenarios. 中文：构建常态和高峰车流一键预设。 */
    private JPanel buildTrafficPresets() {
        JPanel panel = panelColumn();
        panel.add(panelHeading(text("sim.trafficPresets"), text("sim.trafficPresets.note")));
        panel.add(Box.createVerticalStrut(10));
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        buttons.setOpaque(false);
        JButton normal = new UiButton(text("sim.traffic.normal"));
        JButton rush = new UiButton(text("sim.traffic.rush"));
        styleActionButton(normal, UiTheme.GREEN);
        styleActionButton(rush, UiTheme.AMBER);
        normal.addActionListener(event -> startTrafficPreset(false));
        rush.addActionListener(event -> startTrafficPreset(true));
        buttons.add(normal);
        buttons.add(rush);
        panel.add(buttons);
        fitHeight(panel);
        return panel;
    }

    private void startTrafficPreset(boolean rushHour) {
        simulationDraft = null;
        SimulationSettings current = simulator.settings();
        SimulationSettings preset = rushHour
                ? new SimulationSettings(30, 2, 60, 3, 12, current.zoneWeights(), 0, SimulationSettings.Anomaly.NONE)
                : new SimulationSettings(8, 8, 30, 3, 4, current.zoneWeights(), 0, SimulationSettings.Anomaly.NONE);
        simulator.configure(preset);
        simulator.start();
        refreshPage("simulation");
    }

    /** Adds a labeled simulation setting to the form. 中文：将参数名称和输入控件加入仿真表单。 */
    private void addSetting(JPanel form, String name, java.awt.Component value) {
        form.add(label(name, 11, UiTheme.MUTED, true));
        form.add(value);
    }

    /** Creates a bounded integer spinner. 中文：创建有上下限的整数输入框。 */
    private JSpinner spinner(int value, int minimum, int maximum, int step) {
        return new JSpinner(new SpinnerNumberModel(value, minimum, maximum, step));
    }

    /** Reads an integer spinner value. 中文：读取整数输入框的数值。 */
    private int value(JSpinner spinner) {
        return (Integer) spinner.getValue();
    }

    /** Applies the shared control-center button style. 中文：应用控制台统一按钮样式。 */
    private void styleActionButton(JButton button, Color color) {
        button.setFont(UiTheme.SMALL_BOLD);
        button.setForeground(color);
        button.setBackground(Color.WHITE);
        button.setFocusPainted(false);
    }

    /** Locks a card to its content height so the map does not gain blank space. 中文：将卡片限制为内容高度，避免地图区域出现大块空白。 */
    private void fitHeight(JPanel panel) {
        panel.setMaximumSize(new Dimension(Integer.MAX_VALUE, panel.getPreferredSize().height));
    }

    /** Lists actual served destination names. 中文：列出实际服务的目的地名称。 */
    private String hallLabel(String zoneId) {
        return airport.zones().stream().filter(z->z.id().equals(zoneId)).findFirst().map(z->z.terminalIds().stream()
                .map(this::terminalName).collect(Collectors.joining(" / "))).orElse("—");
    }
    /** Returns configured zone names unchanged. 中文：原样读取配置的分区名称。 */
    private String zoneName(String id){return airport.zones().stream().filter(z->z.id().equals(id)).map(AirportLayout.Zone::name).findFirst().orElse(id==null?"—":id);}
    /** Returns configured terminal names unchanged. 中文：原样读取配置的航站楼名称。 */
    private String terminalName(String id){return airport.terminals().stream().filter(t->t.id().equals(id)).map(AirportLayout.Terminal::name).findFirst().orElse(id==null?"—":id);}
    /** Creates a destination selector from actual airport data. 中文：根据实际机场资料创建目的地选择器。 */
    private JComboBox<String> terminalSelector(){
        JComboBox<String> combo=new JComboBox<>(airport.terminals().stream().map(AirportLayout.Terminal::id).toArray(String[]::new));
        combo.setRenderer((list,id,index,selected,focus)->new javax.swing.DefaultListCellRenderer()
                .getListCellRendererComponent(list,terminalName(id),index,selected,focus));return combo;
    }
    /** Reads dynamic destination weights. 中文：读取动态分区权重。 */
    private Map<String,Integer> readWeights(Map<String,JSpinner> inputs){Map<String,Integer> weights=new java.util.LinkedHashMap<>();inputs.forEach((id,input)->weights.put(id,value(input)));return weights;}

    /** Localizes the parking-space category. 中文：返回当前语言下的车位类别名称。 */
    private String categoryText(ParkingSpace space) {
        return text("category." + space.category().name().toLowerCase(java.util.Locale.ROOT));
    }

    /** Localizes the anomaly scenario selector. 中文：返回当前语言下的异常场景名称。 */
    private String anomalyText(SimulationSettings.Anomaly anomaly) {
        if (language == UiLanguage.ENGLISH) {
            return switch (anomaly) {
                case NONE -> "None";
                case MISPARK -> "Misparking";
                case ACCESSIBLE_SPACE_VIOLATION -> "Accessible Space Violation";
                case DEVICE_FAILURE -> "Device Failure";
                case OVERSTAY -> "Overstay";
                case DRIVING_TIMEOUT -> "Driving Timeout";
                case EXIT_DRIVING_TIMEOUT -> "Exit Driving Timeout";
            };
        }
        return switch (anomaly) {
            case NONE -> "无异常";
            case MISPARK -> "错位停车";
            case ACCESSIBLE_SPACE_VIOLATION -> "无障碍车位违规";
            case DEVICE_FAILURE -> "设备故障";
            case OVERSTAY -> "停车超时";
            case DRIVING_TIMEOUT -> "场内行驶超时";
            case EXIT_DRIVING_TIMEOUT -> "出场行驶超时";
        };
    }

    /** Localizes the operational state shown on a space tile. 中文：返回车位状态的当前语言文案。 */
    private String statusText(ParkingSpaceStatus status) {
        return text("status." + status.name().toLowerCase(java.util.Locale.ROOT));
    }

    /** Chooses a live page builder or the existing team-owned placeholder. 中文：按模块选择已接入页面或后续模块占位页。 */
    private JPanel buildModulePage(Module module) {
        return switch (module.id()) {
            case "dashboard" -> buildDashboard(module);
            case "spaces" -> buildSpacesPage(module);
            case "devices" -> buildDevicesPage(module);
            case "simulation" -> buildSimulationPage(module);
            case "security" -> buildSecurityPage(module);
            case "vehicles" -> buildVehiclesPage(module);
            case "backup" -> {
                recoveryPanel = new RecoveryPanel(service, language);
                yield recoveryPanel;
            }
            case "logs" -> {
                StatisticsPanel.State state = statisticsPanel == null ? null : statisticsPanel.state();
                statisticsPanel = new StatisticsPanel(service, clock, language, state);
                yield statisticsPanel;
            }
            case "fees" -> {
                settlementPanel = new SettlementPanel(service, devices, clock, simulator, language, settlementDraft);
                yield settlementPanel;
            }
            case "users" -> {
                membershipPanel = new MembershipPanel(service, clock, language, membershipDraft);
                yield membershipPanel;
            }
            default -> throw new IllegalArgumentException("Unknown module " + module.id());
        };
    }

    /** Builds manual entry, live-session metrics, and controls for each trip stage. 中文：构建入场登记、活动会话指标和车辆流程操作。 */
    private JPanel buildVehiclesPage(Module module) {
        List<ScenarioSimulator.VehicleTrip> trips = simulator.activeTrips();
        JPanel page = pageContainer();
        page.setLayout(new BoxLayout(page, BoxLayout.Y_AXIS));
        page.add(buildPageHeading(module));
        page.add(Box.createVerticalStrut(16));

        vehicleMetrics = dataHost(buildVehicleMetrics(trips));
        page.add(vehicleMetrics);
        page.add(Box.createVerticalStrut(14));
        page.add(buildVehicleEntryForm());
        page.add(Box.createVerticalStrut(14));
        vehicleList = dataHost(buildVehicleTripList(trips));
        page.add(vehicleList);
        return page;
    }

    /** Builds live trip counts separately from the form. 中文：独立构建车辆阶段统计，避免刷新登记表单。 */
    private JPanel buildVehicleMetrics(List<ScenarioSimulator.VehicleTrip> trips) {
        JPanel metrics = new JPanel(new GridLayout(1, 4, 12, 0));
        metrics.setOpaque(false);
        metrics.setMaximumSize(new Dimension(Integer.MAX_VALUE, 138));
        metrics.setAlignmentX(LEFT_ALIGNMENT);
        metrics.add(metric(text("vehicle.metric.assigned"), Long.toString(countTrips(trips, ScenarioSimulator.TripStage.ASSIGNED)),
                text("vehicle.metric.assigned.note"), UiTheme.BLUE));
        metrics.add(metric(text("vehicle.metric.parked"), Long.toString(countTrips(trips, ScenarioSimulator.TripStage.PARKED)),
                text("vehicle.metric.parked.note"), UiTheme.GREEN));
        metrics.add(metric(text("vehicle.metric.departing"), Long.toString(countTrips(trips, ScenarioSimulator.TripStage.DEPARTING)),
                text("vehicle.metric.departing.note"), UiTheme.CYAN));
        metrics.add(metric(text("vehicle.metric.payment"), Long.toString(countTrips(trips, ScenarioSimulator.TripStage.PAYMENT)),
                text("vehicle.metric.payment.note"), UiTheme.AMBER));
        return metrics;
    }

    /** Counts trips in one stage. 中文：统计指定阶段的车辆数。 */
    private long countTrips(List<ScenarioSimulator.VehicleTrip> trips, ScenarioSimulator.TripStage stage) {
        return service.getActiveSessions().stream().filter(session->{var trip=trips.stream().filter(t->t.sessionId().equals(session.id())).findFirst().orElse(null);
            ScenarioSimulator.TripStage phase=trip!=null?trip.stage():session.parkedAt()==null?ScenarioSimulator.TripStage.ASSIGNED:
                    session.leftSpaceAt()==null?ScenarioSimulator.TripStage.PARKED:ScenarioSimulator.TripStage.DEPARTING;
            return phase==stage;}).count();
    }

    private JPanel buildVehicleEntryForm() {
        JPanel panel = panelColumn();
        panel.add(panelHeading(text("vehicle.entry.title"), text("vehicle.entry.note")));
        panel.add(Box.createVerticalStrut(12));
        JTextField plate = new JTextField(vehiclePlateDraft);
        JTextField flight = new JTextField(vehicleFlightDraft);
        JTextField subscription=new JTextField(vehicleSubscriptionDraft);
        listen(subscription,value->vehicleSubscriptionDraft=value);
        JComboBox<UserCategory> category = new JComboBox<>(UserCategory.values());
        JComboBox<String> vehicleType = new JComboBox<>(new String[]{"CAR", "MOTORCYCLE", "VAN"});
        vehicleType.setSelectedItem(vehicleTypeDraft);
        vehicleType.setRenderer((list, item, index, selected, focus) ->
                new javax.swing.DefaultListCellRenderer().getListCellRendererComponent(list,
                        language == UiLanguage.CHINESE ? switch (String.valueOf(item)) {
                            case "MOTORCYCLE" -> "摩托车"; case "VAN" -> "商用车 / 小型巴士"; default -> "汽车";
                        } : item, index, selected, focus));
        vehicleType.addActionListener(event -> vehicleTypeDraft = (String) vehicleType.getSelectedItem());
        category.setSelectedItem(vehicleCategoryDraft);
        category.setRenderer((list, item, index, selected, focus) ->
                new javax.swing.DefaultListCellRenderer().getListCellRendererComponent(
                        list, text("vehicle.category." + item.name().toLowerCase(java.util.Locale.ROOT)),
                        index, selected, focus));
        JComboBox<String> terminal = terminalSelector();
        terminal.setSelectedItem(vehicleTerminalDraft);
        JComboBox<String> gate = new JComboBox<>(airport.gates().stream().filter(AirportLayout.Gate::entryAllowed).map(AirportLayout.Gate::id).toArray(String[]::new));
        gate.setSelectedItem(vehicleGateDraft);
        JSpinner duration = spinner(vehicleDurationDraft, 30, 10080, 30);
        javax.swing.JCheckBox accessible = new javax.swing.JCheckBox(text("vehicle.accessible"), vehicleAccessibleDraft);
        javax.swing.JCheckBox charging = new javax.swing.JCheckBox(text("vehicle.charging"), vehicleChargingDraft);
        accessible.setOpaque(false);
        charging.setOpaque(false);

        listen(plate, value -> vehiclePlateDraft = value);
        listen(flight, value -> vehicleFlightDraft = value);
        category.addActionListener(event -> vehicleCategoryDraft = (UserCategory) category.getSelectedItem());
        terminal.addActionListener(event -> vehicleTerminalDraft = (String) terminal.getSelectedItem());
        gate.addActionListener(event -> vehicleGateDraft = (String) gate.getSelectedItem());
        duration.addChangeListener(event -> vehicleDurationDraft = (Integer) duration.getValue());
        accessible.addActionListener(event -> vehicleAccessibleDraft = accessible.isSelected());
        charging.addActionListener(event -> vehicleChargingDraft = charging.isSelected());

        JPanel fields = new JPanel(new GridLayout(0, 2, 12, 8));
        fields.setOpaque(false);
        addSetting(fields, text("vehicle.plate"), plate);
        addSetting(fields, language == UiLanguage.CHINESE ? "车辆类型" : "Vehicle type", vehicleType);
        addSetting(fields, text("vehicle.category"), category);
        addSetting(fields, text("vehicle.terminal"), terminal);
        addSetting(fields, text("vehicle.gate"), gate);
        addSetting(fields, text("vehicle.flight"), flight);
        addSetting(fields, text("vehicle.duration"), duration);
        addSetting(fields,text("detail.subscription"),subscription);
        fields.add(accessible);
        fields.add(charging);
        panel.add(fields);

        JButton register = new UiButton(text("vehicle.register"));
        styleActionButton(register, UiTheme.BLUE);
        register.addActionListener(event -> registerVehicle(plate, flight, category, terminal, gate,
                duration, accessible, charging));
        panel.add(Box.createVerticalStrut(10));
        panel.add(register);
        fitHeight(panel);
        return panel;
    }

    private void registerVehicle(JTextField plate, JTextField flight, JComboBox<UserCategory> category,
                                 JComboBox<String> terminal, JComboBox<String> gate, JSpinner duration,
                                 javax.swing.JCheckBox accessible, javax.swing.JCheckBox charging) {
        String plateValue = plate.getText().trim();
        if (plateValue.isEmpty()) {
            javax.swing.JOptionPane.showMessageDialog(this, text("vehicle.plate.required"),
                    text("nav.vehicles"), javax.swing.JOptionPane.WARNING_MESSAGE);
            return;
        }
        String flightValue = flight.getText().trim();
        EntryRequest request = new EntryRequest(plateValue, vehicleTypeDraft, (UserCategory) category.getSelectedItem(), emptyAsNull(vehicleSubscriptionDraft),
                (String) gate.getSelectedItem(), flightValue.isEmpty() ? null : flightValue,
                (String) terminal.getSelectedItem(), null, java.time.Duration.ofMinutes((Integer) duration.getValue()),
                accessible.isSelected(), charging.isSelected());
        EntryResult result = simulator.registerVehicle(request);
        if (!result.accepted()) {
            javax.swing.JOptionPane.showMessageDialog(this, text("vehicle.entry.rejected") + "\n" + result.message(),
                    text("nav.vehicles"), javax.swing.JOptionPane.WARNING_MESSAGE);
        } else {
            refreshPage("vehicles");
        }
    }

    /** Lists all business sessions and attaches simulator controls when available. 中文：列出全部业务会话，对可模拟会话提供推进操作。 */
    private JPanel buildVehicleTripList(List<ScenarioSimulator.VehicleTrip> trips) {
        JPanel panel=panelColumn();panel.add(panelHeading(text("vehicle.sessions.title"),text("vehicle.sessions.note")));panel.add(Box.createVerticalStrut(12));
        var sessions=service.getActiveSessions();
        var model=new javax.swing.table.DefaultTableModel(new Object[]{text("vehicle.plate"),text("vehicle.category"),text("vehicle.flightInfo"),
                text("vehicle.assigned"),text("vehicle.actual"),text("vehicle.state"),text("vehicle.entered")},0){
            /** Keeps session records read-only. 中文：会话记录不可直接编辑。 */
            @Override public boolean isCellEditable(int row,int col){return false;}
        };
        for(ParkingSession session:sessions){var trip=trips.stream().filter(t->t.sessionId().equals(session.id())).findFirst().orElse(null);
            String phase=trip==null?text(session.parkedAt()==null?"vehicle.state.assigned":session.leftSpaceAt()==null?"vehicle.state.parked":"vehicle.state.departing"):vehicleTripState(trip);
            model.addRow(new Object[]{session.entry().plate(),text("vehicle.category."+session.entry().userCategory().name().toLowerCase(java.util.Locale.ROOT)),
                    displayBusinessValue(session.entry().flightNumber())+" · "+terminalName(session.entry().terminalId()),session.assignedSpaceId(),displayBusinessValue(session.actualSpaceId()),phase,formatTime(session.enteredAt())});
        }
        javax.swing.JTable table=new javax.swing.JTable(model);table.setRowHeight(30);table.setSelectionMode(javax.swing.ListSelectionModel.SINGLE_SELECTION);table.setFillsViewportHeight(true);
        table.setFont(new java.awt.Font(UiTheme.FONT_FAMILY,java.awt.Font.PLAIN,11));
        JScrollPane scroll=new JScrollPane(table);scroll.setColumnHeaderView(table.getTableHeader());scroll.setPreferredSize(new Dimension(900,Math.min(300,Math.max(90,sessions.size()*30+30))));panel.add(scroll);
        JPanel actions=new JPanel(new FlowLayout(FlowLayout.RIGHT));actions.setOpaque(false);
        JButton details=new UiButton(text("vehicle.details"));JButton advance=new UiButton(text("vehicle.advance"));
        JButton correct = new UiButton(language == UiLanguage.CHINESE ? "巡逻引导移回原车位" : "Patrol: move to assigned space");
        correct.addActionListener(event -> {
            int row = table.getSelectedRow();
            if (row >= 0 && !simulator.correctMisparking(sessions.get(row).id()))
                javax.swing.JOptionPane.showMessageDialog(this, language == UiLanguage.CHINESE
                        ? "请选择已错停的车辆，并确认原车位和两侧设备可用。" : "Select a misparked vehicle and check the assigned space/devices.");
            refreshPage("vehicles");
        });
        details.addActionListener(e->{int row=table.getSelectedRow();if(row>=0)javax.swing.JOptionPane.showMessageDialog(this,sessionDetails(sessions.get(row)),sessions.get(row).entry().plate(),javax.swing.JOptionPane.INFORMATION_MESSAGE);});
        advance.addActionListener(e->{int row=table.getSelectedRow();if(row>=0)trips.stream().filter(t->t.sessionId().equals(sessions.get(row).id())).findFirst().ifPresent(this::advanceVehicle);});
        actions.add(details);actions.add(correct);actions.add(advance);panel.add(actions);if(!sessions.isEmpty())table.setRowSelectionInterval(0,0);fitHeight(panel);return panel;
    }

    /** Shows the actual device wait alongside the trip stage. 中文：在流程阶段旁显示实际设备等待原因。 */
    private String vehicleTripState(ScenarioSimulator.VehicleTrip trip) {
        return trip.waitReason()==ScenarioSimulator.TravelWaitReason.NONE?vehicleStageText(trip.stage()):
                text("vehicle.wait."+trip.waitReason().name().toLowerCase(java.util.Locale.ROOT));
    }

    private String vehicleFlightInfo(ScenarioSimulator.VehicleTrip trip) {
        String terminal = trip.terminalId() == null || trip.terminalId().isBlank()
                ? "—" : terminalName(trip.terminalId());
        return displayBusinessValue(trip.flightNumber()) + " · " + terminal + " · "
                + displayBusinessValue(trip.airline());
    }

    private String displayBusinessValue(String value) {
        return value == null || value.isBlank() ? "—" : value;
    }

    private String vehicleStageText(ScenarioSimulator.TripStage stage) {
        return text("vehicle.state." + stage.name().toLowerCase(java.util.Locale.ROOT));
    }

    private JPanel vehicleActions(ScenarioSimulator.VehicleTrip trip) {
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        actions.setOpaque(false);
        JButton button = new UiButton(text("vehicle.action." + trip.stage().name().toLowerCase(java.util.Locale.ROOT)));
        styleActionButton(button, trip.stage() == ScenarioSimulator.TripStage.PAYMENT ? UiTheme.GREEN : UiTheme.BLUE);
        button.addActionListener(event -> advanceVehicle(trip));
        actions.add(button);
        return actions;
    }

    private void advanceVehicle(ScenarioSimulator.VehicleTrip trip) {
        boolean advanced;
        switch (trip.stage()) {
            case ASSIGNED -> advanced = simulator.confirmArrival(trip.sessionId());
            case PARKED -> advanced = simulator.departVehicle(trip.sessionId());
            case DEPARTING -> advanced = simulator.arriveAtExit(trip.sessionId());
            case PAYMENT -> {
                var exits=airport.gatesFor(trip.actualSpaceId(),false);
                JComboBox<String> exit=new JComboBox<>(exits.stream().map(AirportLayout.Gate::id).toArray(String[]::new));
                if(trip.exitGateId()!=null)exit.setSelectedItem(trip.exitGateId());
                JComboBox<String> method=new JComboBox<>(new String[]{"CARD","MOBILE","SUBSCRIPTION","AUTO"});
                JPanel form=new JPanel(new GridLayout(0,2,8,8));form.add(new JLabel(text("vehicle.exitGate")));form.add(exit);
                form.add(new JLabel(text("vehicle.paymentMethod")));form.add(method);
                if(javax.swing.JOptionPane.showConfirmDialog(this,form,text("vehicle.action.payment"),javax.swing.JOptionPane.OK_CANCEL_OPTION)!=javax.swing.JOptionPane.OK_OPTION)return;
                var result = simulator.payAndExit(trip.sessionId(), (String)exit.getSelectedItem(), (String)method.getSelectedItem());
                advanced = result.gateAllowed();
                if (!advanced) {
                    javax.swing.JOptionPane.showMessageDialog(this, text("vehicle.payment.failed"),
                            text("nav.vehicles"), javax.swing.JOptionPane.WARNING_MESSAGE);
                } else {
                    javax.swing.JOptionPane.showMessageDialog(this,
                            (result.paid()?"":(language==UiLanguage.CHINESE?"已放行、待月结\n":"Exit authorized; monthly debit pending\n"))+text("vehicle.payment.receipt").formatted(result.parkingFee(), result.fine(), result.total()),
                            text("nav.vehicles"), javax.swing.JOptionPane.INFORMATION_MESSAGE);
                }
            }
            default -> advanced = false;
        }
        if (!advanced) {
            javax.swing.JOptionPane.showMessageDialog(this, text("vehicle.action.failed"),
                    text("nav.vehicles"), javax.swing.JOptionPane.WARNING_MESSAGE);
        }
        refreshPage("vehicles");
    }

    /**
     * 中文：创建控制中心页面的共用容器。
     */
    private JPanel pageContainer() {
        JPanel page = new JPanel();
        page.setOpaque(true);
        page.setBackground(UiTheme.BACKGROUND);
        page.setBorder(BorderFactory.createEmptyBorder(22, 30, 28, 30));
        return page;
    }

    /**
     * 中文：构建模块标题及说明区域。
     */
    private JPanel buildPageHeading(Module module) {
        JPanel heading = new JPanel();
        heading.setOpaque(false);
        heading.setAlignmentX(LEFT_ALIGNMENT);
        heading.setLayout(new BoxLayout(heading, BoxLayout.Y_AXIS));
        heading.add(label(text("page.eyebrow"), 10, new Color(111, 131, 160), true));
        heading.add(Box.createVerticalStrut(6));
        heading.add(label("dashboard".equals(module.id())?airport.name()+" · "+text("dashboard.title"):text(module.titleKey()),24,UiTheme.INK,true));
        heading.add(Box.createVerticalStrut(4));
        heading.add(label("dashboard".equals(module.id())?text("dashboard.description").formatted(airport.terminals().size(),airport.zones().size(),airport.gates().size(),airport.spaces().size()):text(module.descriptionKey()),12,UiTheme.MUTED,false));
        fitHeight(heading);
        return heading;
    }

    /**
     * 中文：构建占用、空闲、会话和告警摘要卡片。
     */
    private JPanel buildMetrics() {
        JPanel metrics = new JPanel(new GridLayout(1, 4, 14, 0));
        metrics.setOpaque(false);
        metrics.setMaximumSize(new Dimension(Integer.MAX_VALUE, 142));
        metrics.setAlignmentX(LEFT_ALIGNMENT);
        int totalSpaces = snapshot.totalSpaces();
        int availableSpaces = snapshot.availableSpaces();
        double occupancy = totalSpaces == 0 ? 0 : snapshot.zones().stream().mapToInt(ZoneSnapshot::occupiedSpaces).sum() * 100.0 / totalSpaces;
        long openIncidents = snapshot.recentIncidents().stream().filter(incident -> alertState(incident) != AlertState.RESOLVED).count();
        var sessions=service.getActiveSessions();
        long parked=sessions.stream().filter(visit->visit.parkedAt()!=null&&visit.leftSpaceAt()==null).count();
        long moving=sessions.size()-parked;
        var equipment=devices.queryDevices();long online=equipment.stream().filter(DeviceSnapshot::online).count();
        metrics.add(metric(text("metric.occupancy"),String.format(java.util.Locale.ROOT,"%.1f%%",occupancy),text("dashboard.used").formatted(snapshot.zones().stream().mapToInt(ZoneSnapshot::occupiedSpaces).sum(),totalSpaces),UiTheme.BLUE));
        metrics.add(metric(text("dashboard.parked"),""+parked,text("dashboard.moving").formatted(moving),UiTheme.GREEN));
        metrics.add(metric(text("metric.alerts"),Long.toString(openIncidents),text("metric.alerts.note"),UiTheme.RED));
        metrics.add(metric(text("dashboard.devices"),online+" / "+equipment.size(),text("dashboard.devices.note"),UiTheme.AMBER));
        return metrics;
    }

    /**
     * 中文：构建展示标题、数值和说明的指标卡片。
     */
    private JPanel metric(String title, String value, String note, Color accent) {
        JPanel card = new JPanel();
        card.setBackground(UiTheme.SURFACE);
        card.setBorder(UiTheme.cardBorder(13, 15, 13, 15));
        card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
        card.add(label("●  " + title, 11, accent, true));
        card.add(Box.createVerticalStrut(8));
        card.add(label(value, 25, UiTheme.INK, true));
        card.add(Box.createVerticalStrut(5));
        card.add(label(note, 10, new Color(139, 153, 172), false));
        return card;
    }

    /**
     * 中文：组合分区概览面板和事件面板。
     */
    private JPanel buildOperationsPanels() {
        JPanel panels = new JPanel(new GridLayout(1, 2, 16, 0));
        panels.setOpaque(false);
        panels.setMaximumSize(new Dimension(Integer.MAX_VALUE, 330));
        panels.setAlignmentX(LEFT_ALIGNMENT);
        panels.add(buildZonePanel());
        panels.add(buildEventsPanel());
        return panels;
    }

    /**
     * 中文：构建分区占用情况及状态图例。
     */
    private JPanel buildZonePanel() {
        JPanel panel = panelColumn();
        panel.add(panelHeading(text("panel.zones"), text("panel.zones.subtitle")));
        panel.add(Box.createVerticalStrut(18));
        for (int index = 0; index < snapshot.zones().size(); index++) {
            ZoneSnapshot zone = snapshot.zones().get(index);
            int occupancy = zone.occupancyPercent();
            Color color = occupancy >= 90 ? new Color(205, 76, 86)
                    : occupancy >= 80 ? UiTheme.AMBER : occupancy >= 50 ? UiTheme.BLUE : UiTheme.GREEN;
            String state = occupancy >= 90 ? text("zone.capacity.critical")
                    : occupancy >= 80 ? text("zone.capacity.warning") : text("zone.capacity.normal");
            panel.add(zoneRow(zoneName(zone.zoneId()),
                    text("zone.capacity.detail").formatted(zone.totalSpaces(),
                            availableSpaceCount(zone.zoneId()), state),
                    occupancy, color));
            if (index + 1 < snapshot.zones().size()) {
                panel.add(Box.createVerticalStrut(15));
            }
        }
        panel.add(Box.createVerticalStrut(20));

        JPanel legend = new JPanel(new FlowLayout(FlowLayout.LEFT, 14, 0));
        legend.setOpaque(false);
        legend.add(legendItem(spaceStatusColor(ParkingSpaceStatus.FREE), text("legend.free")));
        legend.add(legendItem(UiTheme.GREEN, text("legend.allocated")));
        legend.add(legendItem(UiTheme.AMBER, text("legend.warning")));
        panel.add(legend);
        return panel;
    }

    private long availableSpaceCount(String zoneId) {
        return snapshot.spaces().stream().filter(space -> space.zoneId().equals(zoneId)
                && space.enabled() && space.status() == ParkingSpaceStatus.FREE).count();
    }

    /**
     * 中文：构建显示分区信息和占用进度的行组件。
     */
    private JPanel zoneRow(String name, String detail, int occupancy, Color color) {
        JPanel row = new JPanel();
        row.setOpaque(false);
        row.setLayout(new BoxLayout(row, BoxLayout.Y_AXIS));

        JPanel labels = new JPanel(new BorderLayout());
        labels.setOpaque(false);
        JLabel zoneName = label(name, 12, new Color(36, 59, 88), true);
        JLabel zoneDetail = label(detail, 10, new Color(135, 149, 168), false);
        JPanel zoneNameGroup = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        zoneNameGroup.setOpaque(false);
        zoneNameGroup.add(zoneName);
        zoneNameGroup.add(Box.createHorizontalStrut(9));
        zoneNameGroup.add(zoneDetail);
        labels.add(zoneNameGroup, BorderLayout.WEST);
        labels.add(label(occupancy + "%", 12, new Color(36, 59, 88), true), BorderLayout.EAST);

        JProgressBar progress = new JProgressBar(0, 100);
        progress.setValue(occupancy);
        progress.setStringPainted(false);
        progress.setBorderPainted(false);
        progress.setForeground(color);
        progress.setBackground(new Color(237, 241, 246));
        progress.setPreferredSize(new Dimension(120, 8));
        progress.setMaximumSize(new Dimension(Integer.MAX_VALUE, 8));
        row.add(labels);
        row.add(Box.createVerticalStrut(8));
        row.add(progress);
        return row;
    }

    /**
     * 中文：构建状态图例中的颜色标识项。
     */
    private JPanel legendItem(Color color, String text) {
        JPanel item = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        item.setOpaque(false);
        JLabel dot = label("●", 10, color, true);
        item.add(dot);
        item.add(label(text, 10, UiTheme.MUTED, false));
        return item;
    }

    /**
     * 中文：构建近期事件列表或无事件时的示例内容。
     */
    private JPanel buildEventsPanel() {
        JPanel panel = panelColumn();
        panel.add(panelHeading(text("panel.events"), text("panel.events.subtitle")));
        panel.add(Box.createVerticalStrut(18));
        if (snapshot.recentIncidents().isEmpty()) {
            panel.add(eventRow("--:--", text("demo.started"), text("demo.sample.data"), UiTheme.GREEN));
        } else {
            for (int index = 0; index < snapshot.recentIncidents().size(); index++) {
                Incident incident = snapshot.recentIncidents().get(index);
                String time = java.time.format.DateTimeFormatter.ofPattern("HH:mm")
                        .withZone(java.time.ZoneId.systemDefault()).format(incident.occurredAt());
                panel.add(eventRow(time, UiText.incidentTitle(language, incident.type()),
                        UiText.incidentMessage(language, incident), UiTheme.AMBER));
                if (index + 1 < snapshot.recentIncidents().size()) {
                    panel.add(new JSeparator());
                }
            }
        }
        return panel;
    }

    /**
     * 中文：构建包含时间、标题和详情的事件行。
     */
    private JPanel eventRow(String time, String title, String detail, Color color) {
        JPanel row = new JPanel(new BorderLayout(10, 0));
        row.setOpaque(false);
        row.setBorder(BorderFactory.createEmptyBorder(8, 0, 8, 0));
        row.add(label("●", 10, color, true), BorderLayout.WEST);

        JPanel copy = new JPanel();
        copy.setOpaque(false);
        copy.setLayout(new BoxLayout(copy, BoxLayout.Y_AXIS));
        copy.add(label(title, 11, new Color(52, 75, 103), true));
        copy.add(Box.createVerticalStrut(5));
        copy.add(label(detail, 10, new Color(132, 147, 167), false));
        row.add(copy, BorderLayout.CENTER);
        row.add(label(time, 10, new Color(135, 149, 168), false), BorderLayout.EAST);
        return row;
    }

    /**
     * 中文：创建采用共用样式的纵向面板。
     */
    private JPanel panelColumn() {
        JPanel panel = new JPanel();
        panel.setBackground(UiTheme.SURFACE);
        panel.setAlignmentX(LEFT_ALIGNMENT);
        panel.setBorder(UiTheme.cardBorder(16, 18, 16, 18));
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        return panel;
    }

    /**
     * 中文：构建面板标题和副标题。
     */
    private JPanel panelHeading(String title, String subtitle) {
        JPanel copy = new JPanel();
        copy.setOpaque(false);
        copy.setLayout(new BoxLayout(copy, BoxLayout.Y_AXIS));
        copy.setAlignmentX(LEFT_ALIGNMENT);
        JLabel titleLabel = label(title, 14, new Color(36, 59, 88), true);
        titleLabel.setAlignmentX(LEFT_ALIGNMENT);
        JLabel subtitleLabel = label(subtitle, 9, new Color(134, 149, 169), true);
        subtitleLabel.setAlignmentX(LEFT_ALIGNMENT);
        copy.add(titleLabel);
        copy.add(Box.createVerticalStrut(4));
        copy.add(subtitleLabel);
        JPanel heading = new JPanel(new BorderLayout());
        heading.setOpaque(false);
        heading.setAlignmentX(LEFT_ALIGNMENT);
        heading.add(copy, BorderLayout.WEST);
        heading.setMaximumSize(new Dimension(Integer.MAX_VALUE, copy.getPreferredSize().height));
        return heading;
    }

    /** Builds alert triage and patrol-report controls. 中文：构建告警跟进和巡逻报告页面。 */
    private JPanel buildSecurityPage(Module module) {
        JPanel page = pageContainer();
        page.setLayout(new BoxLayout(page, BoxLayout.Y_AXIS));
        page.add(buildPageHeading(module));
        page.add(Box.createVerticalStrut(16));

        securityMetrics = dataHost(buildSecurityMetrics());
        page.add(securityMetrics);
        page.add(Box.createVerticalStrut(14));
        page.add(buildPatrolReportForm());
        page.add(Box.createVerticalStrut(14));
        securityList = dataHost(buildSecurityAlerts());
        page.add(securityList);
        return page;
    }

    /** Builds alert counters without rebuilding patrol input. 中文：独立构建告警计数。 */
    private JPanel buildSecurityMetrics() {
        long newCount = snapshot.recentIncidents().stream().filter(item -> alertState(item) == AlertState.NEW).count();
        long acknowledgedCount = snapshot.recentIncidents().stream()
                .filter(item -> alertState(item) == AlertState.ACKNOWLEDGED).count();
        long resolvedCount = snapshot.recentIncidents().stream()
                .filter(item -> alertState(item) == AlertState.RESOLVED).count();
        JPanel metrics = new JPanel(new GridLayout(1, 3, 12, 0));
        metrics.setOpaque(false);
        metrics.setMaximumSize(new Dimension(Integer.MAX_VALUE, 138));
        metrics.setAlignmentX(LEFT_ALIGNMENT);
        metrics.add(metric(text("security.new"), Long.toString(newCount),
                text("security.new.note"), UiTheme.AMBER));
        metrics.add(metric(text("security.acknowledged"), Long.toString(acknowledgedCount),
                text("security.acknowledged.note"), UiTheme.BLUE));
        metrics.add(metric(text("security.resolved"), Long.toString(resolvedCount),
                text("security.resolved.note"), UiTheme.GREEN));
        return metrics;
    }

    /** Builds current alert rows and actions. 中文：构建当前告警及跟进操作。 */
    private JPanel buildSecurityAlerts() {
        JPanel alertPanel = panelColumn();
        alertPanel.add(panelHeading(text("security.alerts"), text("security.alerts.note")));
        alertPanel.add(Box.createVerticalStrut(10));
        JPanel filters = new JPanel(new FlowLayout(FlowLayout.LEFT, 7, 0));
        filters.setOpaque(false);
        addAlertFilter(filters, "all", text("security.filter.all"));
        addAlertFilter(filters, "new", text("security.filter.new"));
        addAlertFilter(filters, "acknowledged", text("security.filter.acknowledged"));
        addAlertFilter(filters, "resolved", text("security.filter.resolved"));
        alertPanel.add(filters);
        alertPanel.add(Box.createVerticalStrut(8));

        List<Incident> incidents = snapshot.recentIncidents().stream()
                .filter(this::matchesSecurityFilter).limit(100).toList();
        if (incidents.isEmpty()) {
            alertPanel.add(label(text("security.empty"), 12, UiTheme.MUTED, false));
        } else {
            for (int index = 0; index < incidents.size(); index++) {
                alertPanel.add(buildIncidentRow(incidents.get(index)));
                if (index + 1 < incidents.size()) alertPanel.add(new JSeparator());
            }
        }
        fitHeight(alertPanel);
        return alertPanel;
    }

    /** Builds a report form and preserves its draft across live refreshes. 中文：创建巡逻报告表单并保留自动刷新的未提交内容。 */
    private JPanel buildPatrolReportForm() {
        JPanel panel = panelColumn();
        panel.add(panelHeading(text("patrol.form"), text("patrol.form.note")));
        panel.add(Box.createVerticalStrut(12));

        JTextField spaceField = new JTextField(patrolSpaceDraft);
        JTextField plateField = new JTextField(patrolPlateDraft);
        JTextField noteField = new JTextField(patrolNoteDraft);
        JComboBox<Incident.Type> typeField = new JComboBox<>(new Incident.Type[]{
                Incident.Type.PATROL_REPORT,
                Incident.Type.MISPARKING,
                Incident.Type.ACCESSIBLE_SPACE_VIOLATION,
                Incident.Type.DRIVING_TIMEOUT,
                Incident.Type.PARKING_TIMEOUT,
                Incident.Type.DEVICE_FAILURE});
        typeField.setSelectedItem(patrolTypeDraft);
        typeField.setRenderer((list, item, index, selected, focus) ->
                new javax.swing.DefaultListCellRenderer().getListCellRendererComponent(
                        list, UiText.incidentTitle(language, item), index, selected, focus));
        listen(spaceField, value -> patrolSpaceDraft = value);
        listen(plateField, value -> patrolPlateDraft = value);
        listen(noteField, value -> patrolNoteDraft = value);
        typeField.addActionListener(event -> patrolTypeDraft = (Incident.Type) typeField.getSelectedItem());

        JPanel fields = new JPanel(new GridLayout(0, 2, 12, 8));
        fields.setOpaque(false);
        addSetting(fields, text("patrol.space"), spaceField);
        addSetting(fields, text("patrol.plate"), plateField);
        addSetting(fields, text("patrol.type"), typeField);
        addSetting(fields, text("patrol.note"), noteField);
        panel.add(fields);

        JButton submit = new UiButton(text("patrol.submit"));
        styleActionButton(submit, UiTheme.BLUE);
        submit.addActionListener(event -> {
            if (patrolNoteDraft.isBlank()) {
                javax.swing.JOptionPane.showMessageDialog(this, text("patrol.noteRequired"),
                        text("security.title"), javax.swing.JOptionPane.WARNING_MESSAGE);
                return;
            }
            if (!patrolSpaceDraft.isBlank() && service.getSpaceDetails(patrolSpaceDraft).isEmpty()) {
                javax.swing.JOptionPane.showMessageDialog(this, text("patrol.unknownSpace"),
                        text("security.title"), javax.swing.JOptionPane.WARNING_MESSAGE);
                return;
            }
            service.reportPatrolFinding(new PatrolReport(emptyAsNull(patrolSpaceDraft),
                    emptyAsNull(patrolPlateDraft), patrolTypeDraft, patrolNoteDraft, clock.now()));
            patrolSpaceDraft = "";
            patrolPlateDraft = "";
            patrolNoteDraft = "";
            refreshPage("security");
        });
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        actions.setOpaque(false);
        actions.add(submit);
        panel.add(Box.createVerticalStrut(10));
        panel.add(actions);
        fitHeight(panel);
        return panel;
    }

    /** Adds one status filter while retaining the current selection. 中文：添加一个告警状态筛选按钮。 */
    private void addAlertFilter(JPanel filters, String key, String caption) {
        JButton button = new UiButton(caption);
        styleActionButton(button, securityFilter.equals(key) ? UiTheme.BLUE : UiTheme.MUTED);
        button.addActionListener(event -> {
            securityFilter = key;
            refreshPage("security");
        });
        filters.add(button);
    }

    /** Builds one incident row with local handling controls. 中文：构建告警详情、巡逻分派和车位定位操作。 */
    private JPanel buildIncidentRow(Incident incident) {
        AlertState state = alertState(incident);
        JPanel row = new JPanel(new BorderLayout(12, 0));
        row.setOpaque(false);
        row.setBorder(BorderFactory.createEmptyBorder(9, 2, 9, 2));

        JPanel detail = new JPanel();
        detail.setOpaque(false);
        detail.setLayout(new BoxLayout(detail, BoxLayout.Y_AXIS));
        detail.add(label(UiText.incidentTitle(language, incident.type()), 12, UiTheme.INK, true));
        String message = incident.type() == Incident.Type.PATROL_REPORT
                ? incident.message() : UiText.incidentMessage(language, incident);
        detail.add(Box.createVerticalStrut(4));
        detail.add(label(message, 11, UiTheme.MUTED, false));
        detail.add(Box.createVerticalStrut(4));
        detail.add(label(incidentDetails(incident), 10, UiTheme.MUTED, false));
        String assignedPatrol = patrolAssignments.get(incident.id());
        if (assignedPatrol != null) {
            detail.add(Box.createVerticalStrut(4));
            detail.add(label(text("patrol.assigned").formatted(text(assignedPatrol)), 10, UiTheme.BLUE, true));
        }
        row.add(detail, BorderLayout.CENTER);

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 5, 0));
        actions.setOpaque(false);
        if (state == AlertState.NEW) {
            JButton acknowledge = new UiButton(text("security.ack"));
            styleActionButton(acknowledge, UiTheme.BLUE);
            acknowledge.addActionListener(event -> {
                alertStates.put(incident.id(), AlertState.ACKNOWLEDGED);
                patrolAssignments.put(incident.id(), "patrol.alpha");
                refreshPage("security");
            });
            actions.add(acknowledge);
        }
        if (state != AlertState.RESOLVED) {
            JButton resolve = new UiButton(text("security.resolve"));
            styleActionButton(resolve, UiTheme.GREEN);
            resolve.addActionListener(event -> {
                alertStates.put(incident.id(), AlertState.RESOLVED);
                refreshPage("security");
            });
            actions.add(resolve);
        }
        if (incident.spaceId() != null) {
            JButton locate = new UiButton(text("security.locate"));
            styleActionButton(locate, UiTheme.MUTED);
            locate.addActionListener(event -> {
                openSpaceZone(incident.zoneId());
            });
            actions.add(locate);
        }
        JLabel status = label(text("security.state." + state.name().toLowerCase(java.util.Locale.ROOT)),
                10, alertStateColor(state), true);
        JPanel right = new JPanel(new BorderLayout(0, 6));
        right.setOpaque(false);
        right.add(status, BorderLayout.NORTH);
        right.add(actions, BorderLayout.CENTER);
        row.add(right, BorderLayout.EAST);
        return row;
    }

    /** Keeps form drafts synchronized with document edits. 中文：将文本框修改同步到页面状态。 */
    private void listen(JTextField field, Consumer<String> update) {
        field.getDocument().addDocumentListener(new DocumentListener() {
            /** Saves insertions made to a draft field. 中文：保存文本框新增内容。 */
            @Override
            public void insertUpdate(DocumentEvent event) {
                update.accept(field.getText());
            }

            /** Saves removals made to a draft field. 中文：保存文本框删除内容。 */
            @Override
            public void removeUpdate(DocumentEvent event) {
                update.accept(field.getText());
            }

            /** Saves replacements made to a draft field. 中文：保存文本框替换内容。 */
            @Override
            public void changedUpdate(DocumentEvent event) {
                update.accept(field.getText());
            }
        });
    }

    /** Converts a blank optional patrol value to null without altering it. 中文：将空白可选值转为空，不改写已填写的业务值。 */
    private String emptyAsNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    /** Returns the effective handling state, including this run's local overrides. 中文：读取告警处理状态及本次运行的界面覆盖值。 */
    private AlertState alertState(Incident incident) {
        return incident.resolved() ? AlertState.RESOLVED : alertStates.getOrDefault(incident.id(), AlertState.NEW);
    }

    /** Tests whether an incident matches the selected status filter. 中文：判断告警是否符合当前状态筛选。 */
    private boolean matchesSecurityFilter(Incident incident) {
        return securityFilter.equals("all") || alertState(incident).name().equalsIgnoreCase(securityFilter);
    }

    /** Formats incident location, plate, and event time for display. 中文：组合告警位置、车牌和发生时间。 */
    private String incidentDetails(Incident incident) {
        List<String> details = new ArrayList<>();
        if (incident.zoneId() != null) details.add(text("zone.prefix") + incident.zoneId());
        if (incident.spaceId() != null) details.add(incident.spaceId());
        if (incident.plate() != null) details.add(incident.plate());
        if (incident.occurredAt() != null) {
            details.add(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
                    .withZone(java.time.ZoneId.systemDefault()).format(incident.occurredAt()));
        }
        return String.join(" · ", details);
    }

    /** Chooses the alert status color. 中文：返回告警状态对应的显示颜色。 */
    private Color alertStateColor(AlertState state) {
        return switch (state) {
            case NEW -> UiTheme.AMBER;
            case ACKNOWLEDGED -> UiTheme.BLUE;
            case RESOLVED -> UiTheme.GREEN;
        };
    }

    /** Opens a detached layout draft only when no traffic is active. 中文：仅在无活动车辆且暂停时打开布局草稿。 */
    private void openLayoutEditor() {
        if (layoutConsumer == null || simulator.isRunning() || service.getDashboardSnapshot().activeSessions() != 0) {
            javax.swing.JOptionPane.showMessageDialog(this, text("layout.busy"));
            return;
        }
        javax.swing.JDialog dialog = new javax.swing.JDialog(javax.swing.SwingUtilities.getWindowAncestor(this),
                text("layout.title"), java.awt.Dialog.ModalityType.APPLICATION_MODAL);
        dialog.setContentPane(new LayoutEditorPanel(simulator.layout(), language, layout -> {
            if (simulator.isRunning() || service.getDashboardSnapshot().activeSessions() != 0) throw new IllegalStateException();
            layoutConsumer.accept(layout);
            dialog.dispose();
        }));
        dialog.pack();
        dialog.setLocationRelativeTo(this);
        dialog.setVisible(true);
    }

    /** Connects layout application to the composition root. 中文：将布局应用连接到应用装配层。 */
    public void configureLayoutEditor(Consumer<AirportLayout> apply) { layoutConsumer = apply; }

    /** Returns the session-only language. 中文：读取本次运行的语言选择。 */
    public UiLanguage currentLanguage() { return language; }

    /** Returns current navigation. 中文：读取当前页面。 */
    public String currentModule() { return selectedModuleId; }

    /** Restores presentation state after layout replacement. 中文：布局替换后恢复语言和当前页面。 */
    public void restorePresentation(UiLanguage language, String module) {
        this.language = language;
        selectedModuleId = module;
        rebuildInterface();
    }

    /** Releases the Swing timer when replacing or closing this view. 中文：替换或关闭界面时释放定时器。 */
    public void stop() {
        liveTimer.stop(); animationTimer.stop(); ((CardHost)pages).stopTransition();
        if (settlementPanel != null) settlementPanel.disposePage();
        if (membershipPanel != null) membershipPanel.disposePage();
    }

    private void updateOccupancyTable() {
        record SpaceGroup(String zone, mia.parking.core.domain.ParkingSpaceCategory category) { }
        var groups = snapshot.spaces().stream().collect(Collectors.groupingBy(
                space -> new SpaceGroup(space.zoneId(), space.category())));
        var rows = groups.entrySet().stream()
                .sorted(Map.Entry.comparingByKey(java.util.Comparator.comparing(SpaceGroup::zone)
                        .thenComparing(SpaceGroup::category)))
                .map(group -> {
                    var spaces = group.getValue();
                    long used = spaces.stream().filter(space -> space.status() != ParkingSpaceStatus.FREE
                            && (space.status() != ParkingSpaceStatus.DISABLED || space.assignedPlate() != null)).count();
                    long available = spaces.stream().filter(space -> space.enabled()
                            && space.status() == ParkingSpaceStatus.FREE).count();
                    return new Object[]{zoneName(group.getKey().zone()), categoryText(spaces.getFirst()),
                            used, spaces.size(), available,
                            String.format(java.util.Locale.ROOT, "%.1f%%", 100.0 * used / spaces.size())};
                }).toList();
        occupancyTable.update(rows, bilingual("暂无车位", "No parking spaces"));
    }

    private String bilingual(String chinese, String english) {
        return language == UiLanguage.CHINESE ? chinese : english;
    }

    /**
     * 中文：按指定大小、颜色和粗细创建文本标签。
     */
    private JLabel label(String text, int size, Color color, boolean bold) {
        JLabel label = new JLabel(text);
        label.setFont(new java.awt.Font(UiTheme.FONT_FAMILY, bold ? java.awt.Font.BOLD : java.awt.Font.PLAIN, size));
        label.setForeground(color);
        return label;
    }

    /**
     * 中文：按当前语言读取本地化界面文案。
     */
    private String text(String key) {
        return UiText.text(language, key);
    }

    /**
     * 中文：为控制中心卡片页面提供滚动容器行为。
     */
    private static final class CardHost extends JPanel implements Scrollable {
        private float alpha=1;
        private Timer transition;
        /** Starts a short page transition after deliberate navigation. 中文：主动切页时启动轻量过渡。 */
        private void startTransition(){
            stopTransition();if(java.awt.GraphicsEnvironment.isHeadless())return;
            long start=System.nanoTime();alpha=.3f;
            transition=new Timer(16,event->{float progress=Math.min(1,(System.nanoTime()-start)/200000000f);
                alpha=.3f+.7f*(1-(float)Math.pow(1-progress,3));repaint();if(progress>=1)stopTransition();});transition.start();
        }
        /** Stops the timer before replacing the host. 中文：替换容器前停止过渡定时器。 */
        private void stopTransition(){if(transition!=null){transition.stop();transition=null;}alpha=1;}
        /** Paints one consistent transition without affecting printable captures. 中文：统一绘制过渡，打印预览保持最终状态。 */
        @Override public void paint(java.awt.Graphics graphics){
            if(isPaintingForPrint()||alpha>=1){super.paint(graphics);return;}
            Graphics2D g=(Graphics2D)graphics.create();g.setComposite(java.awt.AlphaComposite.SrcOver.derive(alpha));g.translate(0,(1-alpha)*7);super.paint(g);g.dispose();
        }

        /**
         * 中文：创建采用统一背景样式的可滚动卡片容器。
         */
        private CardHost(CardLayout layout) {
            super(layout);
            setBackground(UiTheme.BACKGROUND);
        }

        /** Sizes scrolling to the current page rather than the tallest hidden page.
         * 中文：按当前页面计算滚动高度，避免隐藏设备列表造成大段空白。
         */
        @Override public Dimension getPreferredSize() {
            for (Component child : getComponents()) {
                if (child.isVisible()) return child.getPreferredSize();
            }
            return super.getPreferredSize();
        }

        /**
         * 中文：返回滚动容器首选可视区域尺寸。
         */
        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return new Dimension(1100, 620);
        }

        /**
         * 中文：返回单步滚动距离。
         */
        @Override
        public int getScrollableUnitIncrement(java.awt.Rectangle visibleRect, int orientation, int direction) {
            return 24;
        }

        /**
         * 中文：返回整页滚动距离。
         */
        @Override
        public int getScrollableBlockIncrement(java.awt.Rectangle visibleRect, int orientation, int direction) {
            return Math.max(visibleRect.height - 24, 24);
        }

        /**
         * 中文：使卡片内容宽度跟随视口。
         */
        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        /**
         * 中文：使卡片内容高度保持首选尺寸。
         */
        @Override
        public boolean getScrollableTracksViewportHeight() {
            return false;
        }
    }
}
