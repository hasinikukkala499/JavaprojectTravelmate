import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.sql.*;
import java.util.*;
import java.util.concurrent.*;

/** Travel Mate backend. User and travel records are stored in SQLite. */
public class Main {
    private static final int PORT = 8081;
    private static final String DB_URL = "jdbc:sqlite:travelmate.db";
    private static final Map<String, String> SESSIONS = new ConcurrentHashMap<>();
    private static final SecureRandom RANDOM = new SecureRandom();

    public static void main(String[] args) throws Exception {
        Class.forName("org.sqlite.JDBC");
        initializeDatabase();
        HttpServer server = HttpServer.create(new InetSocketAddress(PORT), 0);
        server.createContext("/api", Main::handleApi);
        server.createContext("/", Main::serveWebsite);
        server.setExecutor(Executors.newCachedThreadPool());
        server.start();
        System.out.println("Travel Mate is running at http://localhost:" + PORT);
        System.out.println("SQLite database: travelmate.db");
        System.out.println("Press Ctrl+C to stop the server.");
    }

    private static Connection connect() throws SQLException {
        Connection c = DriverManager.getConnection(DB_URL);
        try (Statement s = c.createStatement()) { s.execute("PRAGMA foreign_keys = ON"); }
        return c;
    }

    private static void initializeDatabase() throws SQLException {
        try (Connection c = connect(); Statement s = c.createStatement()) {
            s.executeUpdate("CREATE TABLE IF NOT EXISTS users (email TEXT PRIMARY KEY, name TEXT NOT NULL, password_hash TEXT NOT NULL, phone TEXT DEFAULT '')");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS trips (id TEXT PRIMARY KEY, email TEXT NOT NULL, destination TEXT NOT NULL, start_date TEXT NOT NULL, end_date TEXT NOT NULL, travellers INTEGER NOT NULL, travel_style TEXT, notes TEXT, FOREIGN KEY(email) REFERENCES users(email))");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS bookings (id TEXT PRIMARY KEY, email TEXT NOT NULL, service TEXT NOT NULL, reference TEXT, created_at TEXT NOT NULL, FOREIGN KEY(email) REFERENCES users(email))");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS itinerary (id TEXT PRIMARY KEY, email TEXT NOT NULL, day TEXT NOT NULL, activity TEXT NOT NULL, FOREIGN KEY(email) REFERENCES users(email))");
        }
    }

    private static void handleApi(HttpExchange ex) throws IOException {
        ex.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
        ex.getResponseHeaders().set("Access-Control-Allow-Headers", "Content-Type, Authorization");
        ex.getResponseHeaders().set("Access-Control-Allow-Methods", "GET, POST, DELETE, OPTIONS");
        if (ex.getRequestMethod().equalsIgnoreCase("OPTIONS")) { ex.sendResponseHeaders(204, -1); return; }
        String path = ex.getRequestURI().getPath();
        String method = ex.getRequestMethod().toUpperCase(Locale.ROOT);
        Map<String,String> form = readForm(ex);
        try {
            if (path.equals("/api/destinations") && method.equals("GET")) { sendJson(ex,200,destinations()); return; }
            if (path.equals("/api/packages") && method.equals("GET")) { sendJson(ex,200,packages()); return; }
            if (path.equals("/api/register") && method.equals("POST")) { register(ex,form); return; }
            if (path.equals("/api/login") && method.equals("POST")) { login(ex,form); return; }
            if (path.equals("/api/logout") && method.equals("POST")) { SESSIONS.remove(token(ex)); sendJson(ex,200,obj("message","Logged out")); return; }
            String email = authenticatedEmail(ex);
            if (email == null) { sendJson(ex,401,obj("message","Please log in to continue.")); return; }
            if (path.equals("/api/profile") && method.equals("GET")) { sendJson(ex,200,obj("user",getUser(email))); return; }
            if (path.equals("/api/profile") && method.equals("POST")) { updateProfile(ex,form,email); return; }
            if (path.equals("/api/trips") && method.equals("GET")) { sendJson(ex,200,obj("items",getTrips(email))); return; }
            if (path.equals("/api/trips") && method.equals("POST")) { saveTrip(ex,form,email); return; }
            if (path.equals("/api/bookings") && method.equals("GET")) { sendJson(ex,200,obj("items",getBookings(email))); return; }
            if (path.equals("/api/bookings") && method.equals("POST")) { saveBooking(ex,form,email); return; }
            if (path.equals("/api/itinerary") && method.equals("GET")) { sendJson(ex,200,obj("items",getItinerary(email))); return; }
            if (path.equals("/api/itinerary") && method.equals("POST")) { saveItinerary(ex,form,email); return; }
            if (method.equals("DELETE") && path.matches("/api/(trips|bookings|itinerary)/[^/]+")) { deleteRecord(ex,path,email); return; }
            sendJson(ex,404,obj("message","API endpoint not found."));
        } catch (Exception e) {
            e.printStackTrace();
            sendJson(ex,500,obj("message","Server error. Please try again."));
        }
    }

    private static void register(HttpExchange ex, Map<String,String> f) throws Exception {
        String name=f.getOrDefault("name","").trim(), email=f.getOrDefault("email","").trim().toLowerCase(Locale.ROOT), password=f.getOrDefault("password","");
        if(name.isEmpty() || !email.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$") || password.length()<6) { sendJson(ex,400,obj("message","Enter your name, a valid email and a password with at least 6 characters.")); return; }
        String hash=hashPassword(password);
        try (Connection c=connect(); PreparedStatement p=c.prepareStatement("INSERT INTO users(email,name,password_hash,phone) VALUES(?,?,?, '')")) {
            p.setString(1,email); p.setString(2,name); p.setString(3,hash); p.executeUpdate();
        } catch (SQLException e) {
            if (e.getMessage()!=null && e.getMessage().toLowerCase(Locale.ROOT).contains("unique")) { sendJson(ex,409,obj("message","An account with this email already exists.")); return; }
            throw e;
        }
        String t=newToken(); SESSIONS.put(t,email); sendJson(ex,201,obj("token",t,"user",getUser(email)));
    }

    private static void login(HttpExchange ex, Map<String,String> f) throws Exception {
        String email=f.getOrDefault("email","").trim().toLowerCase(Locale.ROOT), password=f.getOrDefault("password","");
        String stored=null;
        try(Connection c=connect(); PreparedStatement p=c.prepareStatement("SELECT password_hash FROM users WHERE email=?")) { p.setString(1,email); try(ResultSet r=p.executeQuery()){if(r.next())stored=r.getString(1);} }
        if(stored==null || !verifyPassword(password,stored)){sendJson(ex,401,obj("message","Email or password is incorrect."));return;}
        String t=newToken(); SESSIONS.put(t,email); sendJson(ex,200,obj("token",t,"user",getUser(email)));
    }

    
    private static Map<String,Object> getUser(String email) throws SQLException {
        try(Connection c=connect();PreparedStatement p=c.prepareStatement("SELECT name,email,phone FROM users WHERE email=?")){p.setString(1,email);try(ResultSet r=p.executeQuery()){if(r.next())return obj("name",r.getString("name"),"email",r.getString("email"),"phone",r.getString("phone"));}}
        return obj("email",email);
    }
    private static void updateProfile(HttpExchange ex,Map<String,String> f,String email)throws Exception{
        String name=f.getOrDefault("name","").trim(),phone=f.getOrDefault("phone","").trim();
        if(name.isEmpty()){sendJson(ex,400,obj("message","Name is required."));return;}
        try(Connection c=connect();PreparedStatement p=c.prepareStatement("UPDATE users SET name=?,phone=? WHERE email=?")){p.setString(1,name);p.setString(2,phone);p.setString(3,email);p.executeUpdate();}
        sendJson(ex,200,obj("user",getUser(email)));
    }
    private static void saveTrip(HttpExchange ex,Map<String,String> f,String email)throws Exception{
        String destination=f.getOrDefault("destination","").trim(),start=f.getOrDefault("startDate","").trim(),end=f.getOrDefault("endDate","").trim();
        if(destination.isEmpty()||start.isEmpty()||end.isEmpty()){sendJson(ex,400,obj("message","Destination and travel dates are required."));return;}
        if(end.compareTo(start)<0){sendJson(ex,400,obj("message","End date must be after start date."));return;}
        int travellers;try{travellers=Integer.parseInt(f.getOrDefault("travellers","1"));if(travellers<1||travellers>20)throw new Exception();}catch(Exception e){sendJson(ex,400,obj("message","Travellers must be between 1 and 20."));return;}
        String id=UUID.randomUUID().toString(),style=f.getOrDefault("travelStyle","Relaxing"),notes=f.getOrDefault("notes","");
        try(Connection c=connect();PreparedStatement p=c.prepareStatement("INSERT INTO trips VALUES(?,?,?,?,?,?,?,?)")){p.setString(1,id);p.setString(2,email);p.setString(3,destination);p.setString(4,start);p.setString(5,end);p.setInt(6,travellers);p.setString(7,style);p.setString(8,notes);p.executeUpdate();}
        sendJson(ex,201,obj("item",obj("id",id,"destination",destination,"startDate",start,"endDate",end,"travellers",travellers,"travelStyle",style,"notes",notes)));
    }
    private static List<Map<String,Object>> getTrips(String email)throws SQLException{
        List<Map<String,Object>> a=new ArrayList<>();try(Connection c=connect();PreparedStatement p=c.prepareStatement("SELECT * FROM trips WHERE email=? ORDER BY rowid DESC")){p.setString(1,email);try(ResultSet r=p.executeQuery()){while(r.next())a.add(obj("id",r.getString("id"),"destination",r.getString("destination"),"startDate",r.getString("start_date"),"endDate",r.getString("end_date"),"travellers",r.getInt("travellers"),"travelStyle",r.getString("travel_style"),"notes",r.getString("notes")));}}return a;
    }
    private static void saveBooking(HttpExchange ex,Map<String,String> f,String email)throws Exception{
        String service=f.getOrDefault("service","").trim(),reference=f.getOrDefault("reference","");if(service.isEmpty()){sendJson(ex,400,obj("message","Please enter a service name."));return;}
        String id=UUID.randomUUID().toString(),date=java.time.LocalDate.now().toString();try(Connection c=connect();PreparedStatement p=c.prepareStatement("INSERT INTO bookings VALUES(?,?,?,?,?)")){p.setString(1,id);p.setString(2,email);p.setString(3,service);p.setString(4,reference);p.setString(5,date);p.executeUpdate();}
        sendJson(ex,201,obj("item",obj("id",id,"service",service,"reference",reference,"createdAt",date)));
    }
    private static List<Map<String,Object>> getBookings(String email)throws SQLException{
        List<Map<String,Object>> a=new ArrayList<>();try(Connection c=connect();PreparedStatement p=c.prepareStatement("SELECT * FROM bookings WHERE email=? ORDER BY rowid DESC")){p.setString(1,email);try(ResultSet r=p.executeQuery()){while(r.next())a.add(obj("id",r.getString("id"),"service",r.getString("service"),"reference",r.getString("reference"),"createdAt",r.getString("created_at")));}}return a;
    }
    private static void saveItinerary(HttpExchange ex,Map<String,String> f,String email)throws Exception{
        String day=f.getOrDefault("day","").trim(),activity=f.getOrDefault("activity","").trim();if(day.isEmpty()||activity.isEmpty()){sendJson(ex,400,obj("message","Day and activity are required."));return;}
        String id=UUID.randomUUID().toString();try(Connection c=connect();PreparedStatement p=c.prepareStatement("INSERT INTO itinerary VALUES(?,?,?,?)")){p.setString(1,id);p.setString(2,email);p.setString(3,day);p.setString(4,activity);p.executeUpdate();}
        sendJson(ex,201,obj("item",obj("id",id,"day",day,"activity",activity)));
    }
    private static List<Map<String,Object>> getItinerary(String email)throws SQLException{
        List<Map<String,Object>> a=new ArrayList<>();try(Connection c=connect();PreparedStatement p=c.prepareStatement("SELECT * FROM itinerary WHERE email=? ORDER BY rowid DESC")){p.setString(1,email);try(ResultSet r=p.executeQuery()){while(r.next())a.add(obj("id",r.getString("id"),"day",r.getString("day"),"activity",r.getString("activity")));}}return a;
    }
    private static void deleteRecord(HttpExchange ex,String path,String email)throws Exception{
        String[] parts=path.split("/");String table=parts[2].equals("trips")?"trips":parts[2].equals("bookings")?"bookings":"itinerary";
        try(Connection c=connect();PreparedStatement p=c.prepareStatement("DELETE FROM "+table+" WHERE id=? AND email=?")){p.setString(1,parts[3]);p.setString(2,email);if(p.executeUpdate()==0){sendJson(ex,404,obj("message","Record not found."));return;}}
        sendJson(ex,200,obj("message","Removed"));
    }

    private static String token(HttpExchange ex){String h=ex.getRequestHeaders().getFirst("Authorization");return h!=null&&h.startsWith("Bearer ")?h.substring(7):"";}
    private static String authenticatedEmail(HttpExchange ex){return SESSIONS.get(token(ex));}
    private static String newToken(){byte[] b=new byte[32];RANDOM.nextBytes(b);return Base64.getUrlEncoder().withoutPadding().encodeToString(b);}
    private static String hashPassword(String password)throws Exception{byte[] salt=new byte[16];RANDOM.nextBytes(salt);PBEKeySpec spec=new PBEKeySpec(password.toCharArray(),salt,120000,256);byte[] hash=SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();spec.clearPassword();return Base64.getEncoder().encodeToString(salt)+":"+Base64.getEncoder().encodeToString(hash);}
    private static boolean verifyPassword(String password,String stored)throws Exception{String[] p=stored.split(":");if(p.length!=2)return false;byte[] salt=Base64.getDecoder().decode(p[0]),expected=Base64.getDecoder().decode(p[1]);PBEKeySpec spec=new PBEKeySpec(password.toCharArray(),salt,120000,256);byte[] actual=SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();spec.clearPassword();return MessageDigest.isEqual(expected,actual);}
    private static Map<String,String> readForm(HttpExchange ex)throws IOException{String body=new String(ex.getRequestBody().readAllBytes(),StandardCharsets.UTF_8);Map<String,String> map=new HashMap<>();for(String pair:body.split("&")){if(pair.isEmpty())continue;String[] p=pair.split("=",2);map.put(URLDecoder.decode(p[0],StandardCharsets.UTF_8),p.length>1?URLDecoder.decode(p[1],StandardCharsets.UTF_8):"");}return map;}
    private static void serveWebsite(HttpExchange ex)throws IOException{String path=ex.getRequestURI().getPath();if(path.equals("/"))path="/index.html";Path root=Paths.get("public").toAbsolutePath().normalize();Path file=root.resolve(path.substring(1)).normalize();if(!file.startsWith(root)||!Files.isRegularFile(file)){byte[] b="Not found".getBytes(StandardCharsets.UTF_8);ex.sendResponseHeaders(404,b.length);ex.getResponseBody().write(b);ex.close();return;}String type=file.toString().endsWith(".css")?"text/css; charset=utf-8":file.toString().endsWith(".js")?"application/javascript; charset=utf-8":"text/html; charset=utf-8";byte[] b=Files.readAllBytes(file);ex.getResponseHeaders().set("Content-Type",type);ex.getResponseHeaders().set("Cache-Control","no-cache");ex.sendResponseHeaders(200,b.length);ex.getResponseBody().write(b);ex.close();}
    private static void sendJson(HttpExchange ex,int status,Object data)throws IOException{byte[] b=toJson(data).getBytes(StandardCharsets.UTF_8);ex.getResponseHeaders().set("Content-Type","application/json; charset=utf-8");ex.sendResponseHeaders(status,b.length);ex.getResponseBody().write(b);ex.close();}
    private static Map<String,Object> obj(Object... pairs){Map<String,Object> m=new LinkedHashMap<>();for(int i=0;i+1<pairs.length;i+=2)m.put(String.valueOf(pairs[i]),pairs[i+1]);return m;}
    private static String toJson(Object v){if(v==null)return"null";if(v instanceof String||v instanceof Character)return"\""+escape(String.valueOf(v))+"\"";if(v instanceof Number||v instanceof Boolean)return v.toString();if(v instanceof Map){StringJoiner j=new StringJoiner(",","{","}");((Map<?,?>)v).forEach((k,x)->j.add(toJson(String.valueOf(k))+":"+toJson(x)));return j.toString();}if(v instanceof Iterable){StringJoiner j=new StringJoiner(",","[","]");for(Object x:(Iterable<?>)v)j.add(toJson(x));return j.toString();}return toJson(String.valueOf(v));}
    private static String escape(String s){return s.replace("\\","\\\\").replace("\"","\\\"").replace("\n","\\n").replace("\r","\\r").replace("\t","\\t");}
    private static List<Map<String,Object>> destinations(){List<Map<String,Object>> a=new ArrayList<>();String[][] rows={{"Goa","India · Beaches"},{"Manali","India · Mountains"},{"Jaipur","India · Heritage"},{"Kerala","India · Backwaters"},{"Varanasi","India · Culture"},{"Ooty","India · Hills"},{"Agra","India · Landmark"},{"Darjeeling","India · Tea gardens"}};for(String[] r:rows)a.add(obj("name",r[0],"region",r[1]));return a;}
    private static List<Map<String,Object>> packages(){return Arrays.asList(obj("name","Coastal Escape","days","3 days","destination","Goa"),obj("name","Mountain Pause","days","4 days","destination","Manali"),obj("name","Royal Weekend","days","2 days","destination","Jaipur"));}
}
