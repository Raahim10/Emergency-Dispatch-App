import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Application;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.*;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.stage.Stage;
import javafx.util.Duration;

import java.util.*;

public class EmergencyDispatchSimulator extends Application {

    // Canvas / UI
    private static final int WIDTH = 1000;
    private static final int HEIGHT = 600;
    private static final int MARGIN = 80;

    // Visual tuning
    private static final double NODE_RADIUS = 10;
    private static final double ROAD_WIDTH = 18;
    private static final double VEHICLE_W = 14;
    private static final double VEHICLE_H = 9;

    // Simulation tuning
    private static final int FRAME_MS = 60;
    private static final int ROAD_CAPACITY = 5; // each road capacity = 5 vehicles

    private final Random rand = new Random();

    // World
    private GridGraph graph;
    private final List<Vehicle> vehicles = new ArrayList<>();
    private final List<Station> stations = new ArrayList<>();
    // Priority Queue: Critical (Severity 1) first, then distance
    private final PriorityQueue<EmergencyCall> emergencyQueue = new PriorityQueue<>((a, b) -> {
        if (a.severity != b.severity) {
            return Integer.compare(a.severity, b.severity); // Ascending: 1 is higher priority than 5
        }
        return Double.compare(a.distanceToNearestStation, b.distanceToNearestStation);
    });
    private final List<EmergencyCall> activeEmergencies = new ArrayList<>();
    private final List<EmergencyVehicle> emergencyVehicles = new ArrayList<>();
    private int simTime = 0;
    private int nextEmergencyCallTime = 0;

    // UI
    private Timeline timeline;
    private Label lblTime, lblCongestion, lblTotal, lblActiveEmergencies;
    private TextField tfRows, tfCols, tfCars, tfAmb, tfPolice, tfFireTrucks, tfMaxPerType;
    private CheckBox cbAutoAddEmergencies;

    @Override
    public void start(Stage primaryStage) {
        BorderPane root = new BorderPane();

        Canvas canvas = new Canvas(WIDTH, HEIGHT);
        root.setCenter(canvas);
        GraphicsContext gc = canvas.getGraphicsContext2D();

        // Controls
        tfRows = new TextField("4");
        tfRows.setPrefWidth(40);
        tfCols = new TextField("5");
        tfCols.setPrefWidth(40);
        tfCars = new TextField("50");
        tfCars.setPrefWidth(50);
        tfAmb = new TextField("5");
        tfAmb.setPrefWidth(40);
        tfPolice = new TextField("5");
        tfPolice.setPrefWidth(40);
        tfFireTrucks = new TextField("5");
        tfFireTrucks.setPrefWidth(40);
        
        // Input for Max Calls Per Type
        tfMaxPerType = new TextField("5");
        tfMaxPerType.setPrefWidth(40);
        Tooltip tt = new Tooltip("Set max active calls per type (e.g., 5 means up to 5 Fire, 5 Police, 5 Medical). Min is always 2.");
        tfMaxPerType.setTooltip(tt);

        cbAutoAddEmergencies = new CheckBox("Auto-Dispatch");
        cbAutoAddEmergencies.setSelected(true);

        Button btnStart = new Button("Start");
        Button btnPause = new Button("Pause");
        Button btnReset = new Button("Reset");

        lblTime = new Label("⏱ Time: 0");
        lblCongestion = new Label("🔴 Jammed: 0");
        lblTotal = new Label("🚗 Total: 0");
        lblActiveEmergencies = new Label("🚨 Calls: 0");

        HBox top = new HBox(8,
                new Label("Grid:"), tfRows, new Label("x"), tfCols,
                new Separator(javafx.geometry.Orientation.VERTICAL),
                new Label("Cars:"), tfCars,
                new Label("Amb:"), tfAmb,
                new Label("Pol:"), tfPolice,
                new Label("Fire:"), tfFireTrucks,
                new Separator(javafx.geometry.Orientation.VERTICAL),
                new Label("Max Active/Type:"), tfMaxPerType,
                cbAutoAddEmergencies,
                btnStart, btnPause, btnReset);
        top.setPadding(new Insets(8));
        top.setAlignment(Pos.CENTER_LEFT);
        
        HBox status = new HBox(15, lblTime, lblTotal, lblCongestion, lblActiveEmergencies);
        status.setPadding(new Insets(5, 8, 5, 8));
        status.setAlignment(Pos.CENTER_LEFT);
        status.setStyle("-fx-background-color: #ddd; -fx-border-color: #bbb;");

        VBox topContainer = new VBox(top, status);
        root.setTop(topContainer);

        // Legend + Smart Management box
        VBox rightBox = new VBox(8);
        rightBox.setPadding(new Insets(8));
        VBox legend = buildLegend();
        rightBox.getChildren().add(legend);
        root.setRight(rightBox);

        // Timeline
        timeline = new Timeline(new KeyFrame(Duration.millis(FRAME_MS), e -> {
            stepSimulation();
            draw(gc);
        }));
        timeline.setCycleCount(Timeline.INDEFINITE);

        btnStart.setOnAction(e -> {
            // ONLY play, do NOT regenerate to prevent weird resets
            timeline.play();
        });
        btnPause.setOnAction(e -> timeline.pause());
        btnReset.setOnAction(e -> {
            timeline.stop();
            buildFromInputs();
            draw(gc);
        });

        // initialize
        buildFromInputs();
        draw(gc);

        Scene scene = new Scene(root);
        primaryStage.setScene(scene);
        primaryStage.setTitle("Smart City Traffic and Emergency Dispatch Simulation");
        primaryStage.show();
    }

    private VBox buildLegend() {
        VBox v = new VBox(8);
        v.setPadding(new Insets(12));
        v.setPrefWidth(260);
        v.setStyle(
                "-fx-background-color: rgba(255,255,255,0.95); -fx-border-color: #44444433; -fx-border-radius: 8; -fx-background-radius: 8;");
        Label title = new Label("Info");
        title.setStyle("-fx-font-weight: bold");
        v.getChildren().add(title);

        v.getChildren().add(legendItemCircle(Color.DODGERBLUE, "Node"));
        v.getChildren().add(legendItemLine(Color.DARKGRAY, "Road"));
        v.getChildren().add(legendItemRect(Color.CYAN, "Car"));
        v.getChildren().add(legendItemRect(Color.WHITE, "Ambulance"));
        v.getChildren().add(legendItemRect(Color.SLATEGRAY, "Police"));
        v.getChildren().add(legendItemRect(Color.ORANGERED, "Fire Truck"));
        v.getChildren().add(legendItemRect(Color.RED, "Congested Road"));
        v.getChildren().add(legendItemCircle(Color.BLUE, "Police Station"));
        v.getChildren().add(legendItemCircle(Color.ORANGERED, "Fire Station"));
        v.getChildren().add(legendItemCircle(Color.LIME, "Hospital"));
        v.getChildren().add(legendItemCircle(Color.RED, "Emergency Call"));
        v.getChildren().add(legendItemCircle(Color.LIMEGREEN, "Resolved Call"));

        v.getChildren().add(new Separator());

        // Smart traffic management explanation box
        VBox smartBox = new VBox(6);
        Label smTitle = new Label("Smart Management");
        smTitle.setStyle("-fx-font-weight: bold;");
        Label sm1 = new Label("• Each road capacity = " + ROAD_CAPACITY + " vehicles");
        Label sm2 = new Label("• Vehicles avoid entering roads\n at/above capacity");
        Label sm3 = new Label("• Ambulance priority over traffic lights");
        Label sm4 = new Label("• Police semi-priority over traffic lights");
        Label sm5 = new Label("• Cars stop at RED, sometimes\n hesitate at YELLOW.");
        Label sm6 = new Label("• EVs park at stations when idle");
        Label sm7 = new Label("• Closest available EV dispatched");
        Label sm8 = new Label("• EVs bypass traffic/lights on calls");
        Label sm9 = new Label("• EVs return to station after resolving");
        Label sm10 = new Label("• Call Load: Fluctates between 2 and User Max");
        smartBox.getChildren().addAll(smTitle, sm1, sm2, sm3, sm4, sm5, sm6, sm7, sm8, sm9, sm10);

        v.getChildren().add(smartBox);

        return v;
    }

    private HBox legendItemCircle(Color c, String text) {
        Canvas cc = new Canvas(24, 18);
        GraphicsContext g = cc.getGraphicsContext2D();
        g.setFill(c);
        g.fillOval(6, 3, 12, 12);
        Label l = new Label(text);
        return new HBox(8, cc, l);
    }

    private HBox legendItemLine(Color c, String text) {
        Canvas cc = new Canvas(36, 18);
        GraphicsContext g = cc.getGraphicsContext2D();
        g.setStroke(c);
        g.setLineWidth(6);
        g.strokeLine(4, 9, 32, 9);
        Label l = new Label(text);
        return new HBox(8, cc, l);
    }

    private HBox legendItemRect(Color c, String text) {
        Canvas cc = new Canvas(36, 18);
        GraphicsContext g = cc.getGraphicsContext2D();
        g.setFill(c);
        g.fillRoundRect(6, 5, 20, 8, 4, 4);
        g.setStroke(Color.BLACK);
        g.strokeRoundRect(6, 5, 20, 8, 4, 4);
        Label l = new Label(text);
        return new HBox(8, cc, l);
    }

    private void buildFromInputs() {
        int rows = clamp(parseInt(tfRows.getText(), 4), 2, 20);
        int cols = clamp(parseInt(tfCols.getText(), 4), 2, 20);
        int cars = clamp(parseInt(tfCars.getText(), 15), 0, 500);
        int amb = clamp(parseInt(tfAmb.getText(), 5), 0, 100);
        int pol = clamp(parseInt(tfPolice.getText(), 5), 0, 100);
        int fireTrucks = clamp(parseInt(tfFireTrucks.getText(), 5), 0, 100);

        graph = GridGraph.generateGrid(rows, cols, WIDTH, HEIGHT, MARGIN, rand);
        vehicles.clear();
        stations.clear();
        emergencyQueue.clear();
        activeEmergencies.clear();
        emergencyVehicles.clear();

        // Generate stations
        generateStations();

        // Generate emergency vehicles at stations
        generateEmergencyVehicles(amb, pol, fireTrucks);

        // Generate regular vehicles
        generateVehiclesOnEdges(cars, 0, 0);

        simTime = 0;
        // Wait 2 seconds (approx 33 frames at 60ms) before starting calls
        nextEmergencyCallTime = (int) (2000 / FRAME_MS); 

        updateLabels();
    }

    private void generateVehiclesOnEdges(int cars, int amb, int police) {
        int total = cars + amb + police;
        List<GridGraph.Edge> candidateEdges = new ArrayList<>(graph.edges());
        if (candidateEdges.isEmpty())
            return;

        for (int i = 0; i < total; i++) {
            VehicleType type;
            if (i < amb)
                type = VehicleType.AMBULANCE;
            else if (i < amb + police)
                type = VehicleType.POLICE;
            else
                type = VehicleType.CAR;

            // choose random road trying to respect capacity
            GridGraph.Edge e = null;
            List<GridGraph.Edge> under = new ArrayList<>();
            for (GridGraph.Edge edge : candidateEdges)
                if (edge.load < ROAD_CAPACITY)
                    under.add(edge);
            if (!under.isEmpty())
                e = under.get(rand.nextInt(under.size()));
            else
                e = candidateEdges.get(rand.nextInt(candidateEdges.size()));

            boolean dirForward = rand.nextBoolean();
            int fromNode = dirForward ? e.u : e.v;
            int toNode = dirForward ? e.v : e.u;
            double progress = rand.nextDouble() * 0.8;
            Vehicle v = new Vehicle(i, fromNode, toNode, type);
            v.onEdge = e;
            v.edgeProgress = progress;
            v.currentSpeed = v.baseSpeed();
            v.heading = Math.atan2(e.y2 - e.y1, e.x2 - e.x1);
            v.lastNode = fromNode;
            v.targetNode = toNode;

            e.load++;
            vehicles.add(v);
        }
    }

    private void stepSimulation() {
        simTime++;

        // Clean up resolved emergencies
        Iterator<EmergencyCall> it = activeEmergencies.iterator();
        while (it.hasNext()) {
            EmergencyCall c = it.next();
            if (c.resolved) {
                c.cleanupTimer--;
                if (c.cleanupTimer <= 0) {
                    it.remove();
                }
            }
        }

        if (cbAutoAddEmergencies.isSelected()) {
            int maxPerType = clamp(parseInt(tfMaxPerType.getText(), 5), 2, 50);
            
            // Count active (unresolved) per type
            long activeFire = activeEmergencies.stream().filter(c -> !c.resolved && c.type == EmergencyType.FIRE).count();
            long activePolice = activeEmergencies.stream().filter(c -> !c.resolved && c.type == EmergencyType.POLICE).count();
            long activeMedical = activeEmergencies.stream().filter(c -> !c.resolved && c.type == EmergencyType.MEDICAL).count();

            // RULE 1: Ensure MINIMUM of 2 per type (Immediate spawn if shortage)
            // We check this every frame, but only spawn if simTime > initial delay
            if (simTime > (2000 / FRAME_MS)) {
                if (activeFire < 1) generateEmergencyCall(EmergencyType.FIRE);
                if (activePolice < 1) generateEmergencyCall(EmergencyType.POLICE);
                if (activeMedical < 1) generateEmergencyCall(EmergencyType.MEDICAL);
            }

            // RULE 2: Fluctuate up to User Max
            // Only spawn extra if we are under the user limit and the timer hits
            if (simTime >= nextEmergencyCallTime) {
                List<EmergencyType> eligible = new ArrayList<>();
                if (activeFire < maxPerType) eligible.add(EmergencyType.FIRE);
                if (activePolice < maxPerType) eligible.add(EmergencyType.POLICE);
                if (activeMedical < maxPerType) eligible.add(EmergencyType.MEDICAL);

                if (!eligible.isEmpty()) {
                    generateEmergencyCall(eligible.get(rand.nextInt(eligible.size())));
                }
                
                // Randomize next spawn time (approx 2-5 seconds)
                nextEmergencyCallTime = simTime + 30 + rand.nextInt(80); 
            }
        }

        // update lights
        for (GridGraph.Node n : graph.nodes) {
            n.light.update();
        }

        // Update emergency vehicles (respond to calls)
        updateEmergencyVehicles();

        // move vehicles
        for (Vehicle v : vehicles) {
            // Handle Emergency Vehicle Specific Logic
            if (v instanceof EmergencyVehicle) {
                EmergencyVehicle ev = (EmergencyVehicle) v;

                // 1. If at station and no call, STAY PUT.
                if (ev.isAtStation && ev.currentEmergency == null) {
                    v.stopped = true;
                    continue; // Skip all movement logic
                }

                // Dispatch Delay
                if (ev.dispatchDelay > 0) {
                    ev.dispatchDelay--;
                    continue; // Don't move while preparing to dispatch
                }

                if (ev.waitingAtEmergency) {
                    continue; // Skip movement while waiting at scene
                }
            }

            // Determine if vehicle should ignore lights/traffic (only if active emergency)
            boolean isRespondingEV = (v instanceof EmergencyVehicle) && ((EmergencyVehicle) v).currentEmergency != null;

            // if not on an edge (sitting at node), try to pick a non-congested neighbor
            if (v.onEdge == null) {
                GridGraph.Node cur = graph.node(v.currentNode);
                if (!cur.neighbors.isEmpty()) {
                    
                    // --- EMERGENCY VEHICLE LOGIC ---
                    if (v instanceof EmergencyVehicle) {
                        EmergencyVehicle ev = (EmergencyVehicle) v;

                        // CASE 1: RESPONDING TO EMERGENCY
                        if (isRespondingEV) {
                            // 1. Immediate override: If we are at the endpoint of the emergency edge, ENTER IT.
                            if (ev.currentEmergency != null && ev.currentEmergency.edgeOnRoad != null) {
                                GridGraph.Edge targetEdge = ev.currentEmergency.edgeOnRoad;
                                if (v.currentNode == targetEdge.u || v.currentNode == targetEdge.v) {
                                    v.onEdge = targetEdge;
                                    v.lastNode = v.currentNode;
                                    v.targetNode = (v.currentNode == targetEdge.u) ? targetEdge.v : targetEdge.u;
                                    v.edgeProgress = 0.0;
                                    v.onEdge.load++;
                                    
                                    // Calc heading
                                    double newHeading = Math.atan2(v.onEdge.y2 - v.onEdge.y1, v.onEdge.x2 - v.onEdge.x1);
                                    if (v.lastNode == v.onEdge.v) {
                                        newHeading = Math.atan2(v.onEdge.y1 - v.onEdge.y2, v.onEdge.x1 - v.onEdge.x2);
                                    }
                                    v.heading = newHeading;
                                    v.currentSpeed = v.baseSpeed();
                                    v.stopped = false;
                                    continue;
                                }
                            }

                            // 2. Standard Path Following
                            if (ev.pathToEmergency != null && ev.pathIndex < ev.pathToEmergency.size()) {
                                int nextNode = ev.pathToEmergency.get(ev.pathIndex);
                                GridGraph.Neighbor target = null;
                                for (GridGraph.Neighbor nb : cur.neighbors) {
                                    if (nb.to == nextNode) {
                                        target = nb;
                                        break;
                                    }
                                }
                                if (target != null) {
                                    v.onEdge = target.edge;
                                    v.edgeProgress = 0.0;
                                    v.currentSpeed = v.baseSpeed();
                                    v.heading = Math.atan2(v.onEdge.y2 - v.onEdge.y1, v.onEdge.x2 - v.onEdge.x1);
                                    v.lastNode = v.currentNode;
                                    v.targetNode = nextNode;
                                    v.onEdge.load++;
                                    ev.pathIndex++;
                                    v.stopped = false;
                                    continue;
                                } else {
                                    // Can't follow path - recalculate
                                    if (ev.currentEmergency != null) {
                                        ev.pathToEmergency = findPath(ev, ev.currentEmergency);
                                        ev.pathIndex = 1; // Start at 1 to skip current node
                                    }
                                }
                            }
                        } 
                        // CASE 2: RETURNING TO STATION (IDLE)
                        else {
                            // If we have a home edge
                            if (ev.stationEdge != null) {
                                int p1 = ev.stationEdge.u;
                                int p2 = ev.stationEdge.v;
                                
                                // If we are at one of the endpoints of the station edge, ENTER the edge
                                if (v.currentNode == p1 || v.currentNode == p2) {
                                    v.onEdge = ev.stationEdge;
                                    v.lastNode = v.currentNode;
                                    v.targetNode = (v.currentNode == p1) ? p2 : p1;
                                    v.edgeProgress = 0.0;
                                    v.onEdge.load++;
                                    
                                    // Calc heading
                                    double newHeading = Math.atan2(v.onEdge.y2 - v.onEdge.y1, v.onEdge.x2 - v.onEdge.x1);
                                    if (v.lastNode == v.onEdge.v) {
                                        newHeading = Math.atan2(v.onEdge.y1 - v.onEdge.y2, v.onEdge.x1 - v.onEdge.x2);
                                    }
                                    v.heading = newHeading;
                                    v.currentSpeed = v.baseSpeed();
                                    v.stopped = false;
                                    continue;
                                }
                                
                                // Calculate path to station edge endpoint if needed
                                // We pick p1 as target for pathfinding
                                
                                if (ev.returnPath == null || ev.returnPathIndex >= ev.returnPath.size() || 
                                   (ev.returnPath.get(ev.returnPath.size()-1) != p1 && ev.returnPath.get(ev.returnPath.size()-1) != p2)) {
                                     // Find path to nearest endpoint of the edge
                                     // Actually just use p1 as a robust target
                                     ev.returnPath = dijkstra(v.currentNode, p1);
                                     ev.returnPathIndex = 1; // Start at 1
                                }
                                
                                // Follow return path obeying traffic
                                if (ev.returnPath != null && ev.returnPathIndex < ev.returnPath.size()) {
                                    int nextNode = ev.returnPath.get(ev.returnPathIndex);
                                    GridGraph.Neighbor targetNb = null;
                                    for (GridGraph.Neighbor nb : cur.neighbors) {
                                        if (nb.to == nextNode) {
                                            if (nb.edge.load < ROAD_CAPACITY) { // Obey capacity
                                                targetNb = nb;
                                            }
                                            break;
                                        }
                                    }
                                    
                                    if (targetNb != null) {
                                        // Move to edge
                                        v.onEdge = targetNb.edge;
                                        v.lastNode = ev.currentNode;
                                        v.targetNode = nextNode;
                                        v.edgeProgress = 0.0;
                                        v.onEdge.load++;
                                        ev.returnPathIndex++;
                                        
                                        // Calc heading
                                        double newHeading = Math.atan2(v.onEdge.y2 - v.onEdge.y1, v.onEdge.x2 - v.onEdge.x1);
                                        if (v.lastNode == v.onEdge.v) {
                                            newHeading = Math.atan2(v.onEdge.y1 - v.onEdge.y2, v.onEdge.x1 - v.onEdge.x2);
                                        }
                                        v.heading = newHeading;
                                        v.currentSpeed = v.baseSpeed();
                                        v.stopped = false;
                                        continue;
                                    } else {
                                        // Blocked or waiting for capacity
                                        v.stopped = true;
                                        continue;
                                    }
                                }
                            }
                        }
                    }

                    // --- REGULAR VEHICLE LOGIC ---
                    if (v.type == VehicleType.CAR) {
                        List<GridGraph.Neighbor> options = new ArrayList<>();
                        for (GridGraph.Neighbor nb : cur.neighbors) {
                            if (nb.edge.load < ROAD_CAPACITY) {
                                // avoid immediate U-turn if possible
                                if (v.lastNode != -1 && nb.to == v.lastNode && cur.neighbors.size() > 1)
                                    continue;
                                options.add(nb);
                            }
                        }
                        if (options.isEmpty()) {
                            // no available road under capacity -> wait
                            v.stopped = true;
                            continue;
                        }
                        GridGraph.Neighbor nb = options.get(rand.nextInt(options.size()));
                        v.onEdge = nb.edge;
                        v.edgeProgress = 0.0;
                        v.currentSpeed = v.baseSpeed();
                        v.heading = Math.atan2(v.onEdge.y2 - v.onEdge.y1, v.onEdge.x2 - v.onEdge.x1);
                        v.lastNode = v.currentNode;
                        v.targetNode = nb.to;
                        v.onEdge.load++;
                        v.stopped = false;
                    }
                }
                continue;
            }

            // traveling on edge
            double moveStep = v.currentSpeed;

            // Traffic Lights: Only obey if NOT responding to emergency
            if (v.edgeProgress < 1e-6) {
                if (!isRespondingEV) {
                    GridGraph.Node fromNode = graph.node(v.lastNode);
                    if (!fromNode.light.allows(v, rand)) {
                        v.stopped = true;
                        continue; // wait
                    } else {
                        v.stopped = false;
                    }
                } else {
                    v.stopped = false; // Emergency vehicles always proceed
                }
            }

            // Congestion slowdown
            if (v.onEdge.load >= ROAD_CAPACITY) {
                if (v.type == VehicleType.CAR) {
                    moveStep = v.baseSpeed() * 0.4; // cars slow down more
                } else if (v.type == VehicleType.POLICE) {
                    moveStep = v.baseSpeed() * 0.7; // police slow less
                } else if (v.type == VehicleType.AMBULANCE) {
                    moveStep = v.baseSpeed() * 0.9; // ambulance almost unaffected
                }
            }

            // --- OVERSHOOT PREVENTION (Emergency Arrival OR Station Parking) ---
            boolean specialArrivalHandled = false;
            
            // 1. ARRIVING AT EMERGENCY
            if (isRespondingEV) {
                EmergencyVehicle ev = (EmergencyVehicle) v;
                if (ev.currentEmergency != null && ev.currentEmergency.edgeOnRoad == ev.onEdge) {
                    // We are on the target edge
                    double targetP = ev.currentEmergency.progressOnEdge;
                    boolean travellingForward = (ev.lastNode == ev.onEdge.u);
                    double effectiveTarget = travellingForward ? targetP : (1.0 - targetP);
                    double current = ev.edgeProgress;

                    // Distance to target in progress units
                    double distToTarget = effectiveTarget - current;

                    if (distToTarget > 0 && distToTarget <= moveStep * 1.5) {
                        // Snap to location
                        ev.edgeProgress = effectiveTarget;
                        ev.waitingAtEmergency = true;
                        ev.waitTimeRemaining = 180; // 3 seconds
                        ev.pathToEmergency = null;
                        ev.pathIndex = 0;
                        specialArrivalHandled = true;
                    }
                }
            } 
            // 2. PARKING AT STATION (Returning)
            else if (v instanceof EmergencyVehicle) {
                EmergencyVehicle ev = (EmergencyVehicle) v;
                // If on our station edge and not responding to anything
                if (ev.stationEdge != null && v.onEdge == ev.stationEdge && ev.currentEmergency == null) {
                    // Target is station progress
                    double targetP = ev.stationEdgeProgress;
                    boolean travellingForward = (ev.lastNode == ev.onEdge.u);
                    double effectiveTarget = travellingForward ? targetP : (1.0 - targetP);
                    double current = ev.edgeProgress;
                    
                    double distToTarget = effectiveTarget - current;
                    
                     // Snap to parking spot if close or passed slightly
                    if (Math.abs(distToTarget) <= moveStep * 1.5) {
                         ev.edgeProgress = effectiveTarget;
                         ev.isAtStation = true; // PARKED
                         v.stopped = true;
                         specialArrivalHandled = true;
                    }
                }
            }

            if (specialArrivalHandled) continue;

            v.edgeProgress += moveStep;

            // bound progress
            if (v.edgeProgress >= 1.0) {
                // arrived at the end of edge
                int arrived = (v.lastNode == v.onEdge.u) ? v.onEdge.v : v.onEdge.u;

                // decrement load on that edge
                v.onEdge.load = Math.max(0, v.onEdge.load - 1);

                // update node state
                v.currentNode = arrived;
                v.onEdge = null;
                v.edgeProgress = 0.0;

                // choose next edge from arrived node
                GridGraph.Node node = graph.node(arrived);

                // --- EMERGENCY VEHICLE ARRIVAL LOGIC ---
                if (isRespondingEV) {
                    EmergencyVehicle ev = (EmergencyVehicle) v;

                    // 1. Force entry onto the emergency edge if we just arrived at one of its endpoints.
                    if (ev.currentEmergency != null && ev.currentEmergency.edgeOnRoad != null) {
                        GridGraph.Edge targetEdge = ev.currentEmergency.edgeOnRoad;
                        if (arrived == targetEdge.u || arrived == targetEdge.v) {
                            v.onEdge = targetEdge;
                            v.lastNode = arrived;
                            v.targetNode = (arrived == targetEdge.u) ? targetEdge.v : targetEdge.u;
                            v.edgeProgress = 0.0;
                            v.onEdge.load++;

                            // Compute new heading
                            double newHeading = Math.atan2(v.onEdge.y2 - v.onEdge.y1, v.onEdge.x2 - v.onEdge.x1);
                            if (v.lastNode == v.onEdge.v) {
                                newHeading = Math.atan2(v.onEdge.y1 - v.onEdge.y2, v.onEdge.x1 - v.onEdge.x2);
                            }
                            
                            // Heading smoothing
                            double angleDelta = smallestAngleDiff(v.heading, newHeading);
                            if (Math.abs(Math.toDegrees(angleDelta)) > 20) {
                                v.currentSpeed = v.baseSpeed() * 0.5;
                            } else {
                                v.currentSpeed = v.baseSpeed();
                            }
                            v.heading = newHeading;
                            v.stopped = false;
                            
                            // Important: reset path index if we are jumping logic
                            ev.pathIndex = ev.pathToEmergency != null ? ev.pathToEmergency.size() : 0; 
                            continue;
                        }
                    }

                    // 2. Standard Path Following (if not at emergency edge yet)
                    if (ev.pathToEmergency != null && ev.pathIndex < ev.pathToEmergency.size()) {
                        int nextNode = ev.pathToEmergency.get(ev.pathIndex);
                        GridGraph.Neighbor target = null;
                        for (GridGraph.Neighbor nb : node.neighbors) {
                            if (nb.to == nextNode) {
                                // Emergency vehicles can use congested roads (priority)
                                target = nb;
                                break;
                            }
                        }
                        if (target != null) {
                            v.onEdge = target.edge;
                            v.lastNode = arrived;
                            v.targetNode = nextNode;
                            v.edgeProgress = 0.0;
                            v.onEdge.load++;
                            ev.pathIndex++;

                            // compute new heading
                            double newHeading = Math.atan2(v.onEdge.y2 - v.onEdge.y1, v.onEdge.x2 - v.onEdge.x1);
                            if (v.lastNode == v.onEdge.v) {
                                newHeading = Math.atan2(v.onEdge.y1 - v.onEdge.y2, v.onEdge.x1 - v.onEdge.x2);
                            }
                            double angleDelta = smallestAngleDiff(v.heading, newHeading);
                            double absDeg = Math.abs(Math.toDegrees(angleDelta));
                            if (absDeg > 20) {
                                v.currentSpeed = v.baseSpeed() * 0.5;
                            } else {
                                v.currentSpeed = v.baseSpeed();
                            }
                            v.heading = newHeading;
                            v.stopped = false;
                            continue;
                        }
                    }
                }

                // --- REGULAR VEHICLE SELECTION ---
                v.stopped = false; // Ensure not marked stopped incorrectly
            } else {
                // while traveling, if approaching a yellow light at the end node, slow a bit
                int toNode = (v.lastNode == v.onEdge.u) ? v.onEdge.v : v.onEdge.u;
                GridGraph.Node toN = graph.node(toNode);
                if (toN.light.state == TrafficLight.State.YELLOW && v.type == VehicleType.CAR) {
                    if (1.0 - v.edgeProgress < 0.25) {
                        v.currentSpeed = v.baseSpeed() * 0.6;
                    }
                }
            }
        }

        // after moving all vehicles, update labels
        updateLabels();
    }

    private void draw(GraphicsContext gc) {
        // background
        gc.setFill(Color.web("#0b1020"));
        gc.fillRect(0, 0, WIDTH, HEIGHT);

        int congested = 0;

        // draw roads first (so nodes are drawn over them)
        for (GridGraph.Edge e : graph.edges()) {
            
            // Calculate Active Load (Exclude Parked EVs)
            long activeLoad = vehicles.stream()
                .filter(v -> v.onEdge == e)
                .filter(v -> !(v instanceof EmergencyVehicle && ((EmergencyVehicle)v).isAtStation))
                .count();

            if (activeLoad >= ROAD_CAPACITY) {
                gc.setStroke(Color.RED);
                congested++;
            } else {
                gc.setStroke(Color.DARKGRAY);
            }
            gc.setLineWidth(ROAD_WIDTH);
            gc.strokeLine(e.x1, e.y1, e.x2, e.y2);

            // center dashed line
            gc.setLineWidth(2);
            gc.setStroke(Color.WHITE);
            gc.setLineDashes(12);
            gc.strokeLine(e.x1, e.y1, e.x2, e.y2);
            gc.setLineDashes(0);

            // show load near middle (L:current/capacity)
            gc.setFill(Color.WHITE);
            double cx = (e.x1 + e.x2) / 2.0;
            double cy = (e.y1 + e.y2) / 2.0 - 14;
            // Use activeLoad for display instead of raw e.load to be consistent
            gc.fillText("L:" + activeLoad + "/" + ROAD_CAPACITY, cx - 18, cy);
        }

        // draw nodes
        for (GridGraph.Node n : graph.nodes) {
            gc.setFill(Color.DODGERBLUE);
            gc.fillOval(n.x - NODE_RADIUS, n.y - NODE_RADIUS, NODE_RADIUS * 2, NODE_RADIUS * 2);
            gc.setFill(Color.WHITE);
            gc.fillText("N" + n.id, n.x - 9, n.y + 4);
        }

        // draw traffic lights
        for (GridGraph.Node n : graph.nodes) {
            double ox = n.x + 15; // diagonal offset
            double oy = n.y - 40;
            gc.setFill(Color.WHITE);
            gc.fillRoundRect(ox - 4, oy - 8, 18, 36, 6, 6);

            if (n.light.state == TrafficLight.State.GREEN) {
                gc.setFill(Color.LIME);
                gc.fillOval(ox, oy - 6, 10, 10);
            } else if (n.light.state == TrafficLight.State.YELLOW) {
                gc.setFill(Color.GOLD);
                gc.fillOval(ox, oy + 4, 10, 10);
            } else {
                gc.setFill(Color.RED);
                gc.fillOval(ox, oy + 14, 10, 10);
            }
        }

        // Draw stations
        for (Station s : stations) {
            Color stationColor;
            String label;
            if (s.type == StationType.POLICE_STATION) {
                stationColor = Color.BLUE;
                label = "Police";
            } else if (s.type == StationType.FIRE_STATION) {
                stationColor = Color.ORANGERED;
                label = "Fire";
            } else {
                stationColor = Color.LIME;
                label = "Hospital";
            }
            gc.setFill(stationColor);
            gc.fillRect(s.x - 20, s.y - 15, 40, 30);
            gc.setStroke(Color.WHITE);
            gc.setLineWidth(2);
            gc.strokeRect(s.x - 20, s.y - 15, 40, 30);
            gc.setFill(Color.WHITE);
            gc.fillText(label, s.x - 18, s.y + 4);
        }

        // Draw emergency calls
        for (EmergencyCall call : activeEmergencies) {
            Color callColor;
            String label;
            
            if (call.resolved) {
                callColor = Color.LIMEGREEN;
                label = "RESOLVED";
            } else if (call.type == EmergencyType.FIRE) {
                callColor = Color.RED;
                label = "FIRE";
            } else if (call.type == EmergencyType.POLICE) {
                callColor = Color.BLUE;
                label = "POLICE";
            } else {
                callColor = Color.MAGENTA;
                label = "MEDICAL";
            }

            // Draw severity indicator (larger = higher severity)
            double radius = 8 + call.severity * 2;
            gc.setFill(callColor);
            gc.fillOval(call.x - radius, call.y - radius, radius * 2, radius * 2);
            gc.setStroke(Color.WHITE);
            gc.setLineWidth(2);
            gc.strokeOval(call.x - radius, call.y - radius, radius * 2, radius * 2);

            // Draw ID and severity
            gc.setFill(Color.WHITE);
            gc.fillText("E" + call.id, call.x - 12, call.y - radius - 5);
            if (!call.resolved) {
                gc.fillText("S:" + call.severity, call.x - 12, call.y - radius - 18);
            }
            gc.fillText(label, call.x - 20, call.y + radius + 12);

            // Show if assigned
            if (call.assigned && !call.resolved) {
                gc.setFill(Color.YELLOW);
                gc.fillText("ASSIGNED", call.x - 25, call.y + radius + 25);
            }
        }

        // draw vehicles: compute current position along their edge or at node
        for (Vehicle v : vehicles) {
            double vx, vy;
            double heading = v.heading;

            if (v.onEdge == null) {
                // if sitting at node
                GridGraph.Node n = graph.node(v.currentNode);
                vx = n.x;
                vy = n.y;

                // If emergency vehicle is at its home station, position it at the station
                if (v instanceof EmergencyVehicle) {
                    EmergencyVehicle ev = (EmergencyVehicle) v;
                    // If marked parked, snap to station coords
                    if (ev.isAtStation && ev.homeStation != null) {
                         vx = ev.homeStation.x;
                         vy = ev.homeStation.y;
                    }
                }
            } else {
                // compute traveling direction according to which direction we are going
                GridGraph.Edge e = v.onEdge;
                double x1 = e.x1, y1 = e.y1, x2 = e.x2, y2 = e.y2;
                boolean forward = (v.lastNode == e.u);
                double px = forward ? (1 - v.edgeProgress) * x1 + v.edgeProgress * x2
                        : (1 - v.edgeProgress) * x2 + v.edgeProgress * x1;
                double py = forward ? (1 - v.edgeProgress) * y1 + v.edgeProgress * y2
                        : (1 - v.edgeProgress) * y2 + v.edgeProgress * y1;
                vx = px;
                vy = py;
                
                // If parked on the edge (waiting to be dispatched again), snap to station for visual clarity
                if (v instanceof EmergencyVehicle) {
                    EmergencyVehicle ev = (EmergencyVehicle) v;
                    if (ev.isAtStation && ev.homeStation != null) {
                        vx = ev.homeStation.x;
                        vy = ev.homeStation.y;
                    }
                }

                // compute heading based on travel direction to draw rotated rectangle
                heading = forward ? Math.atan2(y2 - y1, x2 - x1) : Math.atan2(y1 - y2, x1 - x2);

                // Smooth rotation interpolation for nicer visual turning:
                double diff = smallestAngleDiff(v.displayHeading, heading);
                double maxStep = Math.toRadians(8);
                if (Math.abs(diff) > maxStep) {
                    v.displayHeading += Math.signum(diff) * maxStep;
                } else {
                    v.displayHeading = heading;
                }
            }

            // color by type
            if (v.type == VehicleType.CAR)
                gc.setFill(Color.CYAN);
            else if (v.type == VehicleType.AMBULANCE)
                gc.setFill(Color.WHITE);
            else if (v.type == VehicleType.FIRE_TRUCK)
                gc.setFill(Color.ORANGERED);
            else
                gc.setFill(Color.SLATEGRAY);

            // draw rotated vehicle
            gc.save();
            gc.translate(vx, vy);
            gc.rotate(Math.toDegrees(v.displayHeading));
            gc.fillRoundRect(-VEHICLE_W / 2.0, -VEHICLE_H / 2.0, VEHICLE_W, VEHICLE_H, 6, 6);
            gc.setStroke(Color.BLACK);
            gc.strokeRoundRect(-VEHICLE_W / 2.0, -VEHICLE_H / 2.0, VEHICLE_W, VEHICLE_H, 6, 6);
            gc.restore();

            // label
            gc.setFill(Color.BLACK);
            String lab;
            if (v.type == VehicleType.CAR)
                lab = "Car";
            else if (v.type == VehicleType.AMBULANCE)
                lab = "Amb";
            else if (v.type == VehicleType.FIRE_TRUCK)
                lab = "Fire";
            else
                lab = "Police";
            gc.fillText(lab, vx - 12, vy - 12);

            // Show emergency target if vehicle is responding
            if (v instanceof EmergencyVehicle) {
                EmergencyVehicle ev = (EmergencyVehicle) v;
                if (ev.currentEmergency != null && !ev.currentEmergency.resolved) {
                    if (ev.waitingAtEmergency) {
                        gc.setFill(Color.GREEN);
                        gc.fillText("HANDLING E" + ev.currentEmergency.id, vx - 50, vy - 22);
                    } else if (ev.dispatchDelay > 0) {
                        gc.setFill(Color.ORANGE);
                        gc.fillText("DISPATCHING...", vx - 50, vy - 22);
                    } else {
                        gc.setFill(Color.YELLOW);
                        gc.fillText("→ E" + ev.currentEmergency.id, vx + 15, vy - 12);
                    }
                } else {
                    // At station or returning
                    if (ev.isAtStation) {
                         gc.setFill(Color.LIGHTGRAY);
                         gc.fillText("At Station", vx - 15, vy - 12);
                    } else {
                         gc.setFill(Color.LIGHTGRAY);
                         gc.fillText("Returning", vx - 15, vy - 12);
                    }
                }
            }

            if (v.stopped && !(v instanceof EmergencyVehicle && ((EmergencyVehicle) v).waitingAtEmergency) && !(v instanceof EmergencyVehicle && ((EmergencyVehicle)v).isAtStation)) {
                gc.setFill(Color.WHITE);
                gc.fillText("Stopped", vx - 60, vy - 22);
            }
        }

        lblCongestion.setText("🔴 Congested Roads: " + congested);
    }

    private void updateLabels() {
        lblTime.setText("⏱ Time: " + simTime);
        lblTotal.setText("🚗 Total: " + vehicles.size());
        lblActiveEmergencies.setText("🚨 Active: " + activeEmergencies.size());
    }

    // ---------------- utilities ----------------
    private int parseInt(String s, int def) {
        try {
            return Integer.parseInt(s.trim());
        } catch (Exception ex) {
            return def;
        }
    }

    private int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    /**
     * Smallest signed angle difference, result in [-PI, PI]
     */
    private static double smallestAngleDiff(double from, double to) {
        double a = to - from;
        while (a <= -Math.PI)
            a += 2 * Math.PI;
        while (a > Math.PI)
            a -= 2 * Math.PI;
        return a;
    }

    // ---------------- Graph structures ----------------
    static class GridGraph {
        final int rows, cols;
        final Node[] nodes;
        final List<Edge> edges = new ArrayList<>();
        final List<List<Neighbor>> adj;

        GridGraph(int rows, int cols) {
            this.rows = rows;
            this.cols = cols;
            nodes = new Node[rows * cols];
            adj = new ArrayList<>(rows * cols);
            for (int i = 0; i < rows * cols; i++)
                adj.add(new ArrayList<>());
        }

        static GridGraph generateGrid(int rows, int cols, int width, int height, int margin, Random rand) {
            GridGraph g = new GridGraph(rows, cols);
            double usableW = width - 2.0 * margin;
            double usableH = height - 2.0 * margin;
            for (int r = 0; r < rows; r++) {
                for (int c = 0; c < cols; c++) {
                    int id = r * cols + c;
                    double x = margin + (usableW) * (c / (double) Math.max(1, cols - 1));
                    double y = margin + (usableH) * (r / (double) Math.max(1, rows - 1));
                    g.nodes[id] = new Node(id, (int) Math.round(x), (int) Math.round(y), new TrafficLight(rand));
                }
            }
            // edges horizontally and vertically
            for (int r = 0; r < rows; r++) {
                for (int c = 0; c < cols; c++) {
                    int id = r * cols + c;
                    if (c + 1 < cols)
                        g.addEdgeUnique(id, id + 1);
                    if (r + 1 < rows)
                        g.addEdgeUnique(id, id + cols);
                }
            }
            return g;
        }

        void addEdgeUnique(int a, int b) {
            if (a == b)
                return;
            if (hasEdge(a, b))
                return;
            Node na = nodes[a];
            Node nb = nodes[b];
            Edge e = new Edge(a, b, na.x, na.y, nb.x, nb.y, ROAD_CAPACITY);
            edges.add(e);
            adj.get(a).add(new Neighbor(b, e));
            adj.get(b).add(new Neighbor(a, e));
            // register neighbor references on nodes for convenience
            nodes[a].neighbors.add(new Neighbor(b, e));
            nodes[b].neighbors.add(new Neighbor(a, e));
        }

        boolean hasEdge(int a, int b) {
            for (Neighbor nb : adj.get(a))
                if (nb.to == b)
                    return true;
            return false;
        }

        Node node(int i) {
            return nodes[i];
        }

        List<Edge> edges() {
            return edges;
        }

        static class Edge {
            final int u, v;
            final double x1, y1, x2, y2;
            int load = 0;
            final int capacity;

            Edge(int u, int v, double x1, double y1, double x2, double y2, int capacity) {
                this.u = u;
                this.v = v;
                this.x1 = x1;
                this.y1 = y1;
                this.x2 = x2;
                this.y2 = y2;
                this.capacity = capacity;
            }
        }

        static class Node {
            final int id, x, y;
            final TrafficLight light;
            final List<Neighbor> neighbors = new ArrayList<>();

            Node(int id, int x, int y, TrafficLight light) {
                this.id = id;
                this.x = x;
                this.y = y;
                this.light = light;
            }
        }

        static class Neighbor {
            final int to;
            final Edge edge;

            Neighbor(int to, Edge edge) {
                this.to = to;
                this.edge = edge;
            }
        }
    }

    // ---------------- Traffic Light ----------------
    static class TrafficLight {
        enum State {
            GREEN, YELLOW, RED
        }

        State state = State.GREEN;
        int timer = 0;
        final int offset;
        final int greenDur, yellowDur, redDur;

        TrafficLight(Random rand) {
            this.greenDur = 60 + rand.nextInt(40); // frames
            this.yellowDur = 12 + rand.nextInt(8);
            this.redDur = 70 + rand.nextInt(50);
            this.offset = rand.nextInt(1000);
        }

        void update() {
            timer++;
            int cycle = (timer + offset) % (greenDur + yellowDur + redDur);
            if (cycle < greenDur)
                state = State.GREEN;
            else if (cycle < greenDur + yellowDur)
                state = State.YELLOW;
            else
                state = State.RED;
        }

        boolean allows(Vehicle v, Random rand) {
            // Only exempt emergency vehicles IF they are responding to an emergency
            if (v instanceof EmergencyVehicle) {
                EmergencyVehicle ev = (EmergencyVehicle) v;
                if (ev.currentEmergency != null) {
                    return true;
                }
            }
            if (state == State.GREEN)
                return true;
            if (state == State.RED)
                return false;
            // YELLOW: cautious cars may stop
            return rand.nextDouble() < 0.6;
        }
    }

    // ---------------- Station ----------------
    enum StationType {
        POLICE_STATION, FIRE_STATION, HOSPITAL
    }

    static class Station {
        final int id;
        final int x, y;
        final StationType type;

        Station(int id, int x, int y, StationType type) {
            this.id = id;
            this.x = x;
            this.y = y;
            this.type = type;
        }
    }

    // ---------------- Emergency Call ----------------
    enum EmergencyType {
        FIRE, POLICE, MEDICAL
    }

    static class EmergencyCall {
        final int id;
        final int x, y;
        final EmergencyType type;
        final int severity; // 1-5, 5 is highest priority
        double distanceToNearestStation;
        boolean assigned = false;
        GridGraph.Edge edgeOnRoad = null; // Edge where emergency is located
        double progressOnEdge = 0.0; // Progress along edge (0-1)
        boolean resolved = false;
        int cleanupTimer = 0;

        EmergencyCall(int id, int x, int y, EmergencyType type, int severity) {
            this.id = id;
            this.x = x;
            this.y = y;
            this.type = type;
            this.severity = severity;
        }
    }

    // ---------------- Vehicle ----------------
    enum VehicleType {
        CAR, AMBULANCE, POLICE, FIRE_TRUCK
    }

    static class Vehicle {
        final int id;
        int currentNode; // current node when not on edge
        int lastNode = -1; // the node we came from (needed to pick next)
        int targetNode = -1; // the node we're heading to (useful)
        GridGraph.Edge onEdge = null;
        double edgeProgress = 0.0; // 0..1 along edge in travel direction
        double currentSpeed = 0.0;
        double heading = 0.0; // actual logical heading for travel
        double displayHeading = 0.0; // used for smooth visual rotation
        final VehicleType type;
        boolean stopped = false;

        Vehicle(int id, int startNode, int destNode, VehicleType type) {
            this.id = id;
            this.currentNode = startNode;
            this.targetNode = destNode;
            this.type = type;
            this.displayHeading = 0.0;
        }

        double baseSpeed() {
            // tuned to FRAME_MS; adjust for smoother visuals
            if (type == VehicleType.AMBULANCE)
                return 0.03; // faster
            if (type == VehicleType.POLICE)
                return 0.025;
            if (type == VehicleType.FIRE_TRUCK)
                return 0.027;
            return 0.010; // cars slower
        }
    }

    // ---------------- Emergency Vehicle ----------------
    static class EmergencyVehicle extends Vehicle {
        final Station homeStation;
        EmergencyCall currentEmergency = null;
        List<Integer> pathToEmergency = null;
        int pathIndex = 0;
        boolean waitingAtEmergency = false;
        int waitTimeRemaining = 0;
        int dispatchDelay = 0;
        
        List<Integer> returnPath = null;
        int returnPathIndex = 0;
        
        GridGraph.Edge stationEdge = null;
        double stationEdgeProgress = 0.0;
        boolean isAtStation = false;

        EmergencyVehicle(int id, int startNode, VehicleType type, Station homeStation) {
            super(id, startNode, startNode, type);
            this.homeStation = homeStation;
        }
    }

    // ---------------- Station Generation ----------------
    private void generateStations() {
        // Only generate stations if they don't exist (preserve location during
        // simulation)
        if (!stations.isEmpty()) {
            return; // Stations already exist, don't regenerate
        }

        List<GridGraph.Edge> edges = graph.edges();
        if (edges.isEmpty())
            return;

        // Generate exactly one of each type
        StationType[] types = { StationType.POLICE_STATION, StationType.FIRE_STATION, StationType.HOSPITAL };
        for (StationType type : types) {
            GridGraph.Edge e = edges.get(rand.nextInt(edges.size()));
            double progress = 0.3 + rand.nextDouble() * 0.4; // Place on road, not at nodes
            double x = e.x1 + (e.x2 - e.x1) * progress;
            double y = e.y1 + (e.y2 - e.y1) * progress;

            // Offset perpendicular to road
            double angle = Math.atan2(e.y2 - e.y1, e.x2 - e.x1) + Math.PI / 2;
            double offset = 25 + rand.nextDouble() * 15;
            x += Math.cos(angle) * offset;
            y += Math.sin(angle) * offset;

            stations.add(new Station(stations.size(), (int) x, (int) y, type));
        }
    }

    // ---------------- Emergency Vehicle Generation ----------------
    private void generateEmergencyVehicles(int ambCount, int policeCount, int fireTruckCount) {
        int vehicleId = vehicles.size();

        // Spawn ambulances at hospitals
        List<Station> hospitals = new ArrayList<>();
        for (Station s : stations) {
            if (s.type == StationType.HOSPITAL)
                hospitals.add(s);
        }
        if (hospitals.isEmpty())
            hospitals = stations; // Fallback

        for (int i = 0; i < ambCount; i++) {
            Station station = hospitals.get(i % hospitals.size());
            EmergencyVehicle ev = spawnVehicleAtStation(vehicleId++, VehicleType.AMBULANCE, station);
            emergencyVehicles.add(ev);
            vehicles.add(ev);
        }

        // Spawn police cars at police stations
        List<Station> policeStations = new ArrayList<>();
        for (Station s : stations) {
            if (s.type == StationType.POLICE_STATION)
                policeStations.add(s);
        }
        if (policeStations.isEmpty())
            policeStations = stations;

        for (int i = 0; i < policeCount; i++) {
            Station station = policeStations.get(i % policeStations.size());
            EmergencyVehicle ev = spawnVehicleAtStation(vehicleId++, VehicleType.POLICE, station);
            emergencyVehicles.add(ev);
            vehicles.add(ev);
        }

        // Spawn fire trucks at fire stations
        List<Station> fireStations = new ArrayList<>();
        for (Station s : stations) {
            if (s.type == StationType.FIRE_STATION)
                fireStations.add(s);
        }
        if (fireStations.isEmpty())
            fireStations = stations;

        for (int i = 0; i < fireTruckCount; i++) {
            Station station = fireStations.get(i % fireStations.size());
            EmergencyVehicle ev = spawnVehicleAtStation(vehicleId++, VehicleType.FIRE_TRUCK, station);
            emergencyVehicles.add(ev);
            vehicles.add(ev);
        }
    }

    // Helper method to spawn vehicle exactly on road at station location
    private EmergencyVehicle spawnVehicleAtStation(int vehicleId, VehicleType type, Station station) {
        // Find the edge closest to the station
        GridGraph.Edge closestEdge = null;
        double minDist = Double.MAX_VALUE;
        double bestProgress = 0.0;

        for (GridGraph.Edge e : graph.edges()) {
            // Calculate distance from station to edge
            double dx = e.x2 - e.x1;
            double dy = e.y2 - e.y1;
            double edgeLen = Math.sqrt(dx * dx + dy * dy);

            if (edgeLen < 1e-6)
                continue;

            // Project station onto edge
            double t = ((station.x - e.x1) * dx + (station.y - e.y1) * dy) / (edgeLen * edgeLen);
            t = Math.max(0, Math.min(1, t)); // Clamp to [0, 1]

            double projX = e.x1 + t * dx;
            double projY = e.y1 + t * dy;

            double dist = Math.sqrt((station.x - projX) * (station.x - projX) +
                    (station.y - projY) * (station.y - projY));

            if (dist < minDist) {
                minDist = dist;
                closestEdge = e;
                bestProgress = t;
            }
        }

        if (closestEdge == null) {
            // Fallback: use nearest node
            int nearestNode = findNearestNode(station.x, station.y);
            EmergencyVehicle ev = new EmergencyVehicle(vehicleId, nearestNode, type, station);
            ev.currentNode = nearestNode;
            ev.lastNode = -1;
            ev.onEdge = null;
            ev.edgeProgress = 0.0;
            return ev;
        }

        // Spawn vehicle on the edge at the station location
        int fromNode = closestEdge.u;
        int toNode = closestEdge.v;
        double spawnProgress;
        
        // Randomly choose direction, but start exactly at the station projection
        if (rand.nextBoolean()) {
            // Travel from u to v
            fromNode = closestEdge.u;
            toNode = closestEdge.v;
            spawnProgress = bestProgress;
        } else {
            // Travel from v to u
            fromNode = closestEdge.v;
            toNode = closestEdge.u;
            spawnProgress = 1.0 - bestProgress;
        }

        EmergencyVehicle ev = new EmergencyVehicle(vehicleId, fromNode, type, station);
        ev.onEdge = closestEdge;
        ev.edgeProgress = spawnProgress;
        ev.currentNode = fromNode;
        ev.lastNode = -1; // No valid last node since we spawned on edge
        ev.targetNode = toNode;
        ev.currentSpeed = ev.baseSpeed();
        
        // Save station location on edge
        ev.stationEdge = closestEdge;
        ev.stationEdgeProgress = bestProgress; // Save raw 0..1 from u->v
        ev.isAtStation = true; // Spawn as parked
        
        // Set Heading
        double dx = closestEdge.x2 - closestEdge.x1;
        double dy = closestEdge.y2 - closestEdge.y1;
        if (fromNode == closestEdge.v) {
            dx = -dx;
            dy = -dy;
        }
        ev.heading = Math.atan2(dy, dx);
        ev.displayHeading = ev.heading;
        
        closestEdge.load++;

        return ev;
    }

    // ---------------- Emergency Call Generation ----------------
    private void generateEmergencyCall(EmergencyType forcedType) {
        List<GridGraph.Edge> edges = graph.edges();
        if (edges.isEmpty())
            return;

        EmergencyType type = (forcedType != null) ? forcedType : 
                EmergencyType.values()[rand.nextInt(EmergencyType.values().length)];
        
        int severity = 1 + rand.nextInt(5); // 1 to 5

        GridGraph.Edge e = null;
        double x = 0, y = 0, progress = 0;
        
        // Find a valid location not overlapping with stations or other calls
        boolean overlap;
        int attempts = 0;
        do {
            overlap = false;
            attempts++;
            
            e = edges.get(rand.nextInt(edges.size()));
            progress = 0.2 + rand.nextDouble() * 0.6;
            double ex = e.x1 + (e.x2 - e.x1) * progress;
            double ey = e.y1 + (e.y2 - e.y1) * progress;

            // Offset perpendicular to road
            double angle = Math.atan2(e.y2 - e.y1, e.x2 - e.x1) + Math.PI / 2;
            double offset = 30 + rand.nextDouble() * 20;
            x = ex + Math.cos(angle) * offset;
            y = ey + Math.sin(angle) * offset;
            
            // Check station overlap
            for (Station s : stations) {
                if (Math.sqrt((s.x - x)*(s.x - x) + (s.y - y)*(s.y - y)) < 60) {
                    overlap = true;
                    break;
                }
            }
            if (overlap) continue;
            
            // Check other active calls overlap
            for (EmergencyCall c : activeEmergencies) {
                 if (Math.sqrt((c.x - x)*(c.x - x) + (c.y - y)*(c.y - y)) < 60) {
                    overlap = true;
                    break;
                }
            }
            
        } while (overlap && attempts < 50);

        if (overlap) return; // Failed to find spot

        // Use a unique ID counter for emergency calls
        int callId = activeEmergencies.size();
        for (EmergencyCall existing : activeEmergencies) {
            if (existing.id >= callId) {
                callId = existing.id + 1;
            }
        }
        EmergencyCall call = new EmergencyCall(callId, (int) x, (int) y, type, severity);

        // Store edge information for precise positioning
        call.edgeOnRoad = e;
        call.progressOnEdge = progress;

        // Calculate distance to nearest appropriate station
        double minDist = Double.MAX_VALUE;
        for (Station s : stations) {
            if (isStationTypeForEmergency(s.type, type)) {
                double dist = Math.sqrt((s.x - x) * (s.x - x) + (s.y - y) * (s.y - y));
                if (dist < minDist)
                    minDist = dist;
            }
        }
        call.distanceToNearestStation = minDist;

        activeEmergencies.add(call);
        emergencyQueue.offer(call);
    }

    private boolean isStationTypeForEmergency(StationType stationType, EmergencyType emergencyType) {
        if (emergencyType == EmergencyType.FIRE)
            return stationType == StationType.FIRE_STATION;
        if (emergencyType == EmergencyType.POLICE)
            return stationType == StationType.POLICE_STATION;
        if (emergencyType == EmergencyType.MEDICAL)
            return stationType == StationType.HOSPITAL;
        return false;
    }

    // ---------------- Emergency Vehicle Update ----------------
    private void updateEmergencyVehicles() {
        // 1. Assign EVs to Calls (Global Optimization: Highest priority calls get closest available EVs)
        
        // Get unassigned, unresolved calls
        List<EmergencyCall> openCalls = new ArrayList<>();
        for(EmergencyCall c : emergencyQueue) {
            if(!c.assigned && !c.resolved) openCalls.add(c);
        }
        
        // Sort by priority (Severity DESC, then Distance ASC - though distance in queue is to station, here we check actual EV dist)
        // The queue is already a PriorityQueue based on severity/station-dist, but iterating it is unordered.
        openCalls.sort((a, b) -> {
            if (a.severity != b.severity) return Integer.compare(b.severity, a.severity);
            return Double.compare(a.distanceToNearestStation, b.distanceToNearestStation);
        });

        // For each high-priority call, find the CLOSEST available EV
        for (EmergencyCall call : openCalls) {
            EmergencyVehicle bestEV = null;
            double minDist = Double.MAX_VALUE;

            // Iterate ALL EVs to find the absolute closest one that is available and matching type
            for (EmergencyVehicle ev : emergencyVehicles) {
                if (ev.currentEmergency == null && !ev.waitingAtEmergency && getEmergencyTypeForVehicle(ev.type) == call.type) {
                    double d = getDistanceFromVehicleToEmergency(ev, call);
                    if (d < minDist) {
                        minDist = d;
                        bestEV = ev;
                    }
                }
            }

            if (bestEV != null) {
                 // Assign
                 call.assigned = true;
                 bestEV.currentEmergency = call;
                 bestEV.pathToEmergency = findPath(bestEV, call);
                 bestEV.pathIndex = 1; // Start at 1 to skip start node
                 bestEV.waitingAtEmergency = false;
                 bestEV.waitTimeRemaining = 0;
                 bestEV.dispatchDelay = 20; // Short delay before starting
                 bestEV.returnPath = null; // Clear any return path
                 bestEV.isAtStation = false; // "Leaving garage"
            }
        }

        // 2. Update status of assigned EVs (Check if done waiting)
        for (EmergencyVehicle ev : emergencyVehicles) {
            if (ev.waitingAtEmergency) {
                ev.waitTimeRemaining--;
                if (ev.waitTimeRemaining <= 0) {
                    // Done waiting, mark emergency as resolved
                    if (ev.currentEmergency != null) {
                        ev.currentEmergency.resolved = true;
                        ev.currentEmergency.cleanupTimer = 100; // Show green for ~6 seconds
                        emergencyQueue.remove(ev.currentEmergency);
                    }
                    ev.currentEmergency = null;
                    ev.pathToEmergency = null;
                    ev.pathIndex = 0;
                    ev.waitingAtEmergency = false;
                    // Will naturally start returning to station in next stepSimulation
                }
            }
        }
    }

    private double getVehicleX(Vehicle v) {
        if (v.onEdge == null) {
            return graph.node(v.currentNode).x;
        }
        GridGraph.Edge e = v.onEdge;
        boolean forward = (v.lastNode == e.u);
        return forward ? (1 - v.edgeProgress) * e.x1 + v.edgeProgress * e.x2
                : (1 - v.edgeProgress) * e.x2 + v.edgeProgress * e.x1;
    }

    private double getVehicleY(Vehicle v) {
        if (v.onEdge == null) {
            return graph.node(v.currentNode).y;
        }
        GridGraph.Edge e = v.onEdge;
        boolean forward = (v.lastNode == e.u);
        return forward ? (1 - v.edgeProgress) * e.y1 + v.edgeProgress * e.y2
                : (1 - v.edgeProgress) * e.y2 + v.edgeProgress * e.y1;
    }

    private double getDistanceFromVehicleToEmergency(EmergencyVehicle ev, EmergencyCall call) {
        double vx = getVehicleX(ev);
        double vy = getVehicleY(ev);
        return Math.sqrt((call.x - vx) * (call.x - vx) + (call.y - vy) * (call.y - vy));
    }

    private EmergencyType getEmergencyTypeForVehicle(VehicleType vehicleType) {
        if (vehicleType == VehicleType.AMBULANCE)
            return EmergencyType.MEDICAL;
        if (vehicleType == VehicleType.POLICE)
            return EmergencyType.POLICE;
        if (vehicleType == VehicleType.FIRE_TRUCK)
            return EmergencyType.FIRE;
        return EmergencyType.MEDICAL; // Default
    }

    // ---------------- Pathfinding (Dijkstra's Algorithm) ----------------
    private List<Integer> findPath(EmergencyVehicle ev, EmergencyCall call) {
        int startNode = ev.currentNode;
        int endNode = findNearestNode(call.x, call.y);
        return dijkstra(startNode, endNode);
    }

    private List<Integer> dijkstra(int start, int end) {
        int n = graph.nodes.length;
        double[] dist = new double[n];
        int[] prev = new int[n];
        boolean[] visited = new boolean[n];

        Arrays.fill(dist, Double.MAX_VALUE);
        Arrays.fill(prev, -1);
        dist[start] = 0.0;

        PriorityQueue<NodeDist> pq = new PriorityQueue<>((a, b) -> Double.compare(a.dist, b.dist));
        pq.offer(new NodeDist(start, 0.0));

        while (!pq.isEmpty()) {
            NodeDist current = pq.poll();
            int u = current.node;

            if (visited[u])
                continue;
            visited[u] = true;

            if (u == end)
                break;

            for (GridGraph.Neighbor nb : graph.adj.get(u)) {
                int v = nb.to;
                if (visited[v])
                    continue;

                double edgeWeight = Math.sqrt(
                        (nb.edge.x2 - nb.edge.x1) * (nb.edge.x2 - nb.edge.x1) +
                                (nb.edge.y2 - nb.edge.y1) * (nb.edge.y2 - nb.edge.y1));
                // Penalize congested roads
                if (nb.edge.load >= ROAD_CAPACITY)
                    edgeWeight *= 2.0;

                double alt = dist[u] + edgeWeight;
                if (alt < dist[v]) {
                    dist[v] = alt;
                    prev[v] = u;
                    pq.offer(new NodeDist(v, alt));
                }
            }
        }

        // Reconstruct path
        List<Integer> path = new ArrayList<>();
        if (prev[end] == -1 && end != start)
            return null; // No path found

        int current = end;
        while (current != -1) {
            path.add(0, current);
            current = prev[current];
        }

        return path.size() > 1 ? path : null;
    }

    private int findNearestNode(double x, double y) {
        int nearest = 0;
        double minDist = Double.MAX_VALUE;
        for (GridGraph.Node n : graph.nodes) {
            double dist = Math.sqrt((n.x - x) * (n.x - x) + (n.y - y) * (n.y - y));
            if (dist < minDist) {
                minDist = dist;
                nearest = n.id;
            }
        }
        return nearest;
    }

    // Helper class for Dijkstra's algorithm
    static class NodeDist {
        int node;
        double dist;

        NodeDist(int node, double dist) {
            this.node = node;
            this.dist = dist;
        }
    }

    public static void main(String[] args) {
        launch(args);
    }
}
