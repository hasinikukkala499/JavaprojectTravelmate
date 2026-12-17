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

/**
 * Travel Mate backend.
 * Uses Java built-in HttpServer and SQLite (via JDBC) for persistent storage
 * of users, sessions, destinations, famous places, travel packages, plans,
 * trips, demo bookings, and itineraries.
 */
public class Main {
    private static final int DEFAULT_PORT = 8081;
    private static final String DB_URL = "jdbc:sqlite:travelmate.db";
    private static final Map<String, String> SESSIONS = new ConcurrentHashMap<>();
    private static final SecureRandom RANDOM = new SecureRandom();

    public static void main(String[] args) throws Exception {
        int port = DEFAULT_PORT;
        if (args.length > 0) {
            try { port = Integer.parseInt(args[0]); } catch (NumberFormatException ignored) {}
        }
        Class.forName("org.sqlite.JDBC");
        initializeDatabase();
        loadSessions();

        HttpServer server = HttpServer.create(new InetSocketAddress(port), 0);
        server.createContext("/api", Main::handleApi);
        server.createContext("/", Main::serveWebsite);
        server.setExecutor(Executors.newCachedThreadPool());
        server.start();

        System.out.println("Travel Mate is running at http://localhost:" + port);
        System.out.println("SQLite database connected: travelmate.db");
        System.out.println("Press Ctrl+C to stop the server.");
    }

    private static Connection connect() throws SQLException {
        Connection c = DriverManager.getConnection(DB_URL);
        try (Statement s = c.createStatement()) {
            s.execute("PRAGMA foreign_keys = ON");
        }
        return c;
    }

    private static void initializeDatabase() throws SQLException {
        try (Connection c = connect(); Statement s = c.createStatement()) {
            s.executeUpdate("CREATE TABLE IF NOT EXISTS users ("
                    + "email TEXT PRIMARY KEY, "
                    + "name TEXT NOT NULL, "
                    + "password_hash TEXT NOT NULL, "
                    + "phone TEXT DEFAULT '')");

            s.executeUpdate("CREATE TABLE IF NOT EXISTS sessions ("
                    + "token TEXT PRIMARY KEY, "
                    + "email TEXT NOT NULL, "
                    + "created_at TEXT NOT NULL, "
                    + "FOREIGN KEY(email) REFERENCES users(email) ON DELETE CASCADE)");

            s.executeUpdate("CREATE TABLE IF NOT EXISTS trips ("
                    + "id TEXT PRIMARY KEY, "
                    + "email TEXT NOT NULL, "
                    + "from_city TEXT DEFAULT '', "
                    + "destination TEXT NOT NULL, "
                    + "start_date TEXT NOT NULL, "
                    + "end_date TEXT NOT NULL, "
                    + "travellers INTEGER NOT NULL, "
                    + "travel_style TEXT, "
                    + "notes TEXT, "
                    + "FOREIGN KEY(email) REFERENCES users(email) ON DELETE CASCADE)");

            s.executeUpdate("CREATE TABLE IF NOT EXISTS bookings ("
                    + "id TEXT PRIMARY KEY, "
                    + "email TEXT NOT NULL, "
                    + "service TEXT NOT NULL, "
                    + "category TEXT DEFAULT 'General', "
                    + "destination TEXT DEFAULT '', "
                    + "travel_date TEXT DEFAULT '', "
                    + "details TEXT DEFAULT '', "
                    + "amount TEXT DEFAULT '', "
                    + "status TEXT DEFAULT 'Confirmed (Demo)', "
                    + "reference TEXT, "
                    + "created_at TEXT NOT NULL, "
                    + "FOREIGN KEY(email) REFERENCES users(email) ON DELETE CASCADE)");

            s.executeUpdate("CREATE TABLE IF NOT EXISTS itinerary ("
                    + "id TEXT PRIMARY KEY, "
                    + "email TEXT NOT NULL, "
                    + "day TEXT NOT NULL, "
                    + "activity TEXT NOT NULL, "
                    + "FOREIGN KEY(email) REFERENCES users(email) ON DELETE CASCADE)");

            s.executeUpdate("CREATE TABLE IF NOT EXISTS destinations ("
                    + "id TEXT PRIMARY KEY, "
                    + "name TEXT NOT NULL, "
                    + "region TEXT NOT NULL, "
                    + "image TEXT NOT NULL, "
                    + "description TEXT NOT NULL, "
                    + "best_time TEXT NOT NULL, "
                    + "display_order INTEGER NOT NULL)");

            s.executeUpdate("CREATE TABLE IF NOT EXISTS famous_places ("
                    + "id TEXT PRIMARY KEY, "
                    + "destination_id TEXT NOT NULL, "
                    + "name TEXT NOT NULL, "
                    + "category TEXT NOT NULL, "
                    + "description TEXT NOT NULL, "
                    + "timing TEXT NOT NULL, "
                    + "FOREIGN KEY(destination_id) REFERENCES destinations(id) ON DELETE CASCADE)");

            s.executeUpdate("CREATE TABLE IF NOT EXISTS packages ("
                    + "id TEXT PRIMARY KEY, "
                    + "destination_id TEXT NOT NULL, "
                    + "destination TEXT NOT NULL, "
                    + "name TEXT NOT NULL, "
                    + "tag TEXT NOT NULL, "
                    + "days TEXT NOT NULL, "
                    + "price TEXT NOT NULL, "
                    + "description TEXT NOT NULL, "
                    + "FOREIGN KEY(destination_id) REFERENCES destinations(id) ON DELETE CASCADE)");

            s.executeUpdate("CREATE TABLE IF NOT EXISTS package_plans ("
                    + "id TEXT PRIMARY KEY, "
                    + "package_id TEXT NOT NULL, "
                    + "tier TEXT NOT NULL, "
                    + "title TEXT NOT NULL, "
                    + "days TEXT NOT NULL, "
                    + "price TEXT NOT NULL, "
                    + "stay TEXT NOT NULL, "
                    + "transport TEXT NOT NULL, "
                    + "highlights TEXT NOT NULL, "
                    + "itinerary_summary TEXT NOT NULL, "
                    + "plan_order INTEGER NOT NULL, "
                    + "FOREIGN KEY(package_id) REFERENCES packages(id) ON DELETE CASCADE)");

            // Safe migrations for pre-existing travelmate.db files
            ensureColumn(c, "trips", "from_city", "TEXT DEFAULT ''");
            ensureColumn(c, "bookings", "category", "TEXT DEFAULT 'General'");
            ensureColumn(c, "bookings", "destination", "TEXT DEFAULT ''");
            ensureColumn(c, "bookings", "travel_date", "TEXT DEFAULT ''");
            ensureColumn(c, "bookings", "details", "TEXT DEFAULT ''");
            ensureColumn(c, "bookings", "amount", "TEXT DEFAULT ''");
            ensureColumn(c, "bookings", "status", "TEXT DEFAULT 'Confirmed (Demo)'");

            seedCatalog(c);
        }
    }

    private static void ensureColumn(Connection c, String table, String column, String definition) throws SQLException {
        boolean exists = false;
        try (Statement s = c.createStatement(); ResultSet rs = s.executeQuery("PRAGMA table_info(" + table + ")")) {
            while (rs.next()) {
                if (column.equalsIgnoreCase(rs.getString("name"))) {
                    exists = true;
                    break;
                }
            }
        }
        if (!exists) {
            try (Statement s = c.createStatement()) {
                s.executeUpdate("ALTER TABLE " + table + " ADD COLUMN " + column + " " + definition);
            }
        }
    }

    private static void seedCatalog(Connection c) throws SQLException {
        boolean autoCommit = c.getAutoCommit();
        c.setAutoCommit(false);
        try {
            String[][] destRows = {
                {"goa", "Goa", "India · Beaches", "https://images.unsplash.com/photo-1512343879784-a960bf40e7f2?auto=format&fit=crop&w=900&q=85", "Golden beaches, Portuguese heritage and laid-back coastal sunsets.", "Nov – Feb", "1"},
                {"manali", "Manali", "India · Mountains", "https://images.unsplash.com/photo-1626621341517-bbf3d9990a23?auto=format&fit=crop&w=900&q=85", "Snow-dusted Himalayan valleys, pine forests and adventure trails.", "Oct – Jun", "2"},
                {"jaipur", "Jaipur", "India · Heritage", "https://images.unsplash.com/photo-1599661046827-dacff0c0f09a?auto=format&fit=crop&w=900&q=85", "The Pink City of royal forts, sandstone palaces and vibrant bazaars.", "Oct – Mar", "3"},
                {"kerala", "Kerala", "India · Backwaters", "https://images.unsplash.com/photo-1602216056096-3b40cc0c9944?auto=format&fit=crop&w=900&q=85", "Serene palm-lined backwaters, misty tea hills and spice gardens.", "Sep – Mar", "4"},
                {"varanasi", "Varanasi", "India · Culture", "https://images.unsplash.com/photo-1561361513-2d000a50f0dc?auto=format&fit=crop&w=900&q=85", "Ancient riverfront ghats, evening Ganga Aarti and timeless spirituality.", "Oct – Mar", "5"},
                {"ooty", "Ooty", "India · Hills", "https://images.unsplash.com/photo-1597074866923-dc0589150358?auto=format&fit=crop&w=900&q=85", "Cool Nilgiri hill stations, botanical gardens and heritage toy trains.", "Mar – Jun & Sep – Nov", "6"},
                {"agra", "Agra", "India · Landmark", "https://images.unsplash.com/photo-1564507592333-c60657eea523?auto=format&fit=crop&w=900&q=85", "Home of the iconic Taj Mahal and grand Mughal architectural wonders.", "Oct – Mar", "7"},
                {"darjeeling", "Darjeeling", "India · Tea gardens", "https://images.unsplash.com/photo-1544735716-392fe2489ffa?auto=format&fit=crop&w=900&q=85", "Emerald tea estates, Kanchenjunga sunrises and mountain railways.", "Mar – May & Oct – Dec", "8"}
            };

            try (PreparedStatement p = c.prepareStatement(
                    "INSERT OR REPLACE INTO destinations(id,name,region,image,description,best_time,display_order) VALUES(?,?,?,?,?,?,?)")) {
                for (String[] r : destRows) {
                    p.setString(1, r[0]);
                    p.setString(2, r[1]);
                    p.setString(3, r[2]);
                    p.setString(4, r[3]);
                    p.setString(5, r[4]);
                    p.setString(6, r[5]);
                    p.setInt(7, Integer.parseInt(r[6]));
                    p.addBatch();
                }
                p.executeBatch();
            }

            String[][] placeRows = {
                // Goa
                {"goa-baga", "goa", "Baga & Calangute Beach", "Beach", "Lively shoreline known for water sports, beach shacks and sunset strolls.", "6:00 AM – 10:00 PM"},
                {"goa-aguada", "goa", "Fort Aguada", "Heritage Fort", "17th-century Portuguese sea fort overlooking the Arabian Sea and lighthouse.", "9:30 AM – 6:00 PM"},
                {"goa-bomjesus", "goa", "Basilica of Bom Jesus", "UNESCO Landmark", "Iconic Baroque church in Old Goa showcasing timeless colonial architecture.", "9:00 AM – 6:30 PM"},
                {"goa-dudhsagar", "goa", "Dudhsagar Waterfalls", "Nature & Trek", "Four-tiered milky waterfall nestled inside the lush Bhagwan Mahaveer sanctuary.", "7:00 AM – 4:00 PM"},
                {"goa-palolem", "goa", "Palolem & Chapora Coast", "Scenic Cove", "Crescent-shaped quiet bay ideal for kayaking and panoramic cliff views.", "All day"},
                // Manali
                {"manali-solang", "manali", "Solang Valley", "Adventure", "Snow activities, paragliding, zorbing and cable car rides across alpine slopes.", "8:00 AM – 5:30 PM"},
                {"manali-rohtang", "manali", "Rohtang Pass & Atal Tunnel", "Mountain Pass", "High-altitude snow peaks and dramatic Himalayan vistas along the Manali-Leh highway.", "6:00 AM – 4:00 PM"},
                {"manali-hadimba", "manali", "Hadimba Devi Temple", "Cultural Temple", "16th-century pagoda-style wooden temple surrounded by towering deodar cedar trees.", "8:00 AM – 6:00 PM"},
                {"manali-old", "manali", "Old Manali & Mall Road", "Cafes & Market", "Riverside wooden cafes, artisan boutiques and vibrant local Tibetan markets.", "9:00 AM – 9:30 PM"},
                {"manali-jogini", "manali", "Jogini Waterfall Trail", "Trek & Nature", "Scenic 3 km trek from Vashisht village leading to cascading mountain falls.", "7:00 AM – 5:00 PM"},
                // Jaipur
                {"jaipur-hawa", "jaipur", "Hawa Mahal", "Iconic Palace", "Five-storey pink sandstone Palace of Winds with 953 intricate lattice windows.", "9:00 AM – 5:00 PM"},
                {"jaipur-amber", "jaipur", "Amber Fort & Maota Lake", "Royal Fort", "Hilltop Rajput fortress featuring Sheesh Mahal mirror palace and grand courtyards.", "8:00 AM – 5:30 PM"},
                {"jaipur-citypalace", "jaipur", "City Palace & Jantar Mantar", "Heritage", "Royal residence museum and UNESCO astronomical observatory in the heart of Jaipur.", "9:30 AM – 5:00 PM"},
                {"jaipur-nahargarh", "jaipur", "Nahargarh Fort Sunset Point", "Viewpoint", "Aravalli ridge fort offering sweeping golden-hour panoramas over the Pink City.", "10:00 AM – 10:00 PM"},
                {"jaipur-bapu", "jaipur", "Jal Mahal & Bapu Bazaar", "Shopping & Lake", "Water palace on Man Sagar Lake paired with traditional textiles and handicrafts.", "10:00 AM – 9:00 PM"},
                // Kerala
                {"kerala-alleppey", "kerala", "Alleppey Backwaters", "Houseboat", "Calm palm-fringed canals explored aboard traditional Kettuvallam houseboats.", "All day"},
                {"kerala-munnar", "kerala", "Munnar Tea Gardens", "Hill Station", "Rolling emerald tea plantations, misty valleys and Eravikulam National Park.", "7:00 AM – 6:00 PM"},
                {"kerala-kochi", "kerala", "Fort Kochi & Chinese Nets", "Coastal Heritage", "Historic spice port lanes, colonial cafés and iconic cantilevered fishing nets.", "All day"},
                {"kerala-thekkady", "kerala", "Periyar Wildlife Sanctuary", "Nature & Safari", "Boat safari lake surrounded by spice estates and tropical forest wildlife.", "6:00 AM – 5:00 PM"},
                {"kerala-varkala", "kerala", "Varkala Cliff Beach", "Beach & Cliff", "Dramatic red laterite cliffs overlooking serene Arabian Sea sunsets.", "All day"},
                // Varanasi
                {"varanasi-dasha", "varanasi", "Dashashwamedh Ghat", "Ghat & Aarti", "Vibrant riverfront famous for the mesmerizing evening Ganga Aarti ritual.", "5:00 AM – 9:00 PM"},
                {"varanasi-kashi", "varanasi", "Kashi Vishwanath Corridor", "Sacred Temple", "Historic golden-spired shrine connected directly to the sacred Ganges riverfront.", "4:00 AM – 11:00 PM"},
                {"varanasi-sarnath", "varanasi", "Sarnath Stupa & Museum", "Heritage", "Peaceful Buddhist pilgrimage site with the Dhamek Stupa and Ashoka pillar relics.", "9:00 AM – 5:00 PM"},
                {"varanasi-assi", "varanasi", "Assi Ghat Sunrise Boat Ride", "River Experience", "Morning Subah-e-Banaras classical music and peaceful wooden boat cruises.", "5:00 AM – 8:00 PM"},
                {"varanasi-ramnagar", "varanasi", "Ramnagar Fort", "Riverside Fort", "18th-century sandstone fort and museum on the eastern bank of the Ganga.", "10:00 AM – 5:00 PM"},
                // Ooty
                {"ooty-botanical", "ooty", "Government Botanical Gardens", "Garden", "55-acre terraced garden housing exotic ferns, orchids and a 20-million-year fossil tree.", "7:00 AM – 6:30 PM"},
                {"ooty-lake", "ooty", "Ooty Lake & Boathouse", "Lake & Boating", "Eucalyptus-lined artificial lake popular for paddle boating and cycling paths.", "9:00 AM – 6:00 PM"},
                {"ooty-doddabetta", "ooty", "Doddabetta Peak", "Peak Viewpoint", "Highest Nilgiri summit at 2,637m with telescope house valley views.", "7:00 AM – 6:00 PM"},
                {"ooty-toytrain", "ooty", "Nilgiri Mountain Railway", "UNESCO Train", "Historic steam/diesel hill train chugging through tunnels, bridges and tea slopes.", "7:10 AM – 5:30 PM"},
                {"ooty-pykara", "ooty", "Pykara Falls & Pine Forest", "Nature", "Scenic cascading river falls and tranquil pine woodlands along the Gudalur road.", "8:30 AM – 5:30 PM"},
                // Agra
                {"agra-taj", "agra", "Taj Mahal", "Wonder of the World", "Ivory-white marble mausoleum glowing at sunrise along the Yamuna River.", "6:00 AM – 6:30 PM (Closed Fri)"},
                {"agra-fort", "agra", "Agra Fort", "UNESCO Fortress", "Grand red sandstone Mughal imperial city with Diwan-i-Khas and Taj views.", "6:00 AM – 6:00 PM"},
                {"agra-fatehpur", "agra", "Fatehpur Sikri", "Historic City", "16th-century abandoned Mughal capital famed for Buland Darwaza and Panch Mahal.", "6:00 AM – 6:00 PM"},
                {"agra-mehtab", "agra", "Mehtab Bagh", "Sunset Garden", "Charbagh riverside garden aligned directly across the Yamuna from the Taj Mahal.", "6:00 AM – 6:00 PM"},
                {"agra-itmad", "agra", "Tomb of Itmad-ud-Daulah", "Marble Monument", "Delicate inlaid marble pavilion fondly known as the Baby Taj.", "6:00 AM – 6:00 PM"},
                // Darjeeling
                {"darjeeling-tiger", "darjeeling", "Tiger Hill Sunrise Point", "Viewpoint", "Famous dawn viewpoint revealing golden first light over Mount Kanchenjunga.", "4:00 AM – 6:30 PM"},
                {"darjeeling-batasia", "darjeeling", "Batasia Loop & Toy Train", "Heritage Railway", "Spiral railway loop with landscaped gardens and panoramic Himalayan backdrop.", "5:00 AM – 8:00 PM"},
                {"darjeeling-tea", "darjeeling", "Happy Valley Tea Estate", "Tea Plantation", "Historic organic tea estate offering factory tours and fresh first-flush tastings.", "8:00 AM – 4:30 PM"},
                {"darjeeling-pagoda", "darjeeling", "Peace Pagoda & Monastery", "Spiritual", "Serene hilltop Japanese stupa and Ghoom Monastery with mountain prayer flags.", "4:30 AM – 7:00 PM"},
                {"darjeeling-mall", "darjeeling", "Chowrasta Mall & Observatory", "Town Promenade", "Car-free Victorian ridge promenade ideal for local momos, tea and bookshops.", "All day"}
            };

            try (PreparedStatement p = c.prepareStatement(
                    "INSERT OR REPLACE INTO famous_places(id,destination_id,name,category,description,timing) VALUES(?,?,?,?,?,?)")) {
                for (String[] r : placeRows) {
                    p.setString(1, r[0]);
                    p.setString(2, r[1]);
                    p.setString(3, r[2]);
                    p.setString(4, r[3]);
                    p.setString(5, r[4]);
                    p.setString(6, r[5]);
                    p.addBatch();
                }
                p.executeBatch();
            }

            String[][] pkgRows = {
                {"pkg-goa", "goa", "Goa", "Coastal Escape", "Beach break", "3–5 days", "From ₹4,999", "Sunlit beaches, Portuguese forts and vibrant seaside stays with flexible transport plans."},
                {"pkg-manali", "manali", "Manali", "Mountain Pause", "Himalayan nature", "3–5 days", "From ₹6,499", "Snow valleys, pine forest walks and cozy mountain lodges tailored to your pace."},
                {"pkg-jaipur", "jaipur", "Jaipur", "Royal Weekend", "Heritage & Forts", "2–4 days", "From ₹3,999", "Majestic Amber Fort tours, Pink City palaces and authentic Rajasthani hospitality."},
                {"pkg-kerala", "kerala", "Kerala", "Backwater Serenity", "Houseboat & Hills", "3–6 days", "From ₹7,999", "Alleppey houseboats, Munnar tea hills and coastal heritage in one seamless plan."},
                {"pkg-varanasi", "varanasi", "Varanasi", "Sacred Ghats Journey", "Spiritual & Culture", "2–4 days", "From ₹4,499", "Sunrise boat rides, Ganga Aarti ghats and Sarnath heritage excursions."},
                {"pkg-ooty", "ooty", "Ooty", "Nilgiri Mist Retreat", "Hill Station", "2–4 days", "From ₹4,799", "Botanical gardens, toy train rides and misty Nilgiri tea viewpoints."},
                {"pkg-agra", "agra", "Agra", "Mughal Heritage Trail", "Landmark & History", "2–3 days", "From ₹3,499", "Sunrise Taj Mahal entry, Agra Fort guided walks and Fatehpur Sikri trips."},
                {"pkg-darjeeling", "darjeeling", "Darjeeling", "Himalayan Tea Escape", "Tea & Peaks", "3–5 days", "From ₹6,299", "Tiger Hill sunrises, Himalayan toy train loops and organic tea estate tours."}
            };

            try (PreparedStatement p = c.prepareStatement(
                    "INSERT OR REPLACE INTO packages(id,destination_id,destination,name,tag,days,price,description) VALUES(?,?,?,?,?,?,?,?)")) {
                for (String[] r : pkgRows) {
                    p.setString(1, r[0]);
                    p.setString(2, r[1]);
                    p.setString(3, r[2]);
                    p.setString(4, r[3]);
                    p.setString(5, r[4]);
                    p.setString(6, r[5]);
                    p.setString(7, r[6]);
                    p.setString(8, r[7]);
                    p.addBatch();
                }
                p.executeBatch();
            }

            String[][] planRows = {
                // Goa plans
                {"goa-budget", "pkg-goa", "Budget", "Goa Backpacker Breeze", "3 Days / 2 Nights", "₹4,999", "Standard Beach Hostel / Guesthouse", "AC Sleeper Bus / Sleeper Train", "Baga Beach, Fort Aguada, Anjuna Market", "Day 1: Arrival & Baga Sunset • Day 2: North Goa Forts & Beaches • Day 3: Old Goa Churches & Departure", "1"},
                {"goa-classic", "pkg-goa", "Classic", "Goa Coastal Comfort", "4 Days / 3 Nights", "₹8,999", "3-Star Seaside Resort (Breakfast incl.)", "3AC Train or Economy Flight option", "Calangute, Basilica of Bom Jesus, Dudhsagar Excursion", "Day 1: Check-in & Candolim • Day 2: Old Goa & Spice Farm • Day 3: Dudhsagar Falls • Day 4: Panjim Walk", "2"},
                {"goa-luxury", "pkg-goa", "Luxury", "Goa Signature Villa Retreat", "5 Days / 4 Nights", "₹15,499", "5-Star Beachfront Resort & Pool Suite", "Round-trip Flight + Private Cab", "Private Yacht Sunset, South Goa Palolem, Heritage Tour", "Day 1: Airport Pickup & Resort • Day 2: Private North Goa Tour • Day 3: Sunset Cruise • Day 4: South Goa Coves • Day 5: Departure", "3"},
                // Manali plans
                {"manali-budget", "pkg-manali", "Budget", "Manali Alpine Explorer", "3 Days / 2 Nights", "₹6,499", "Cozy Mountain Homestay", "Overnight Volvo Semi-Sleeper Bus", "Mall Road, Hadimba Temple, Old Manali", "Day 1: Arrival & Mall Road • Day 2: Solang Valley Snow Point • Day 3: Hadimba Temple & Return Bus", "1"},
                {"manali-classic", "pkg-manali", "Classic", "Manali Valley & Snow Classic", "4 Days / 3 Nights", "₹10,999", "3-Star Pine View Cottage (MAP Meals)", "Volvo AC Sleeper + Local Sightseeing Cab", "Solang Valley, Atal Tunnel, Jogini Falls", "Day 1: Arrival & Vashisht Baths • Day 2: Solang & Atal Tunnel • Day 3: Jogini Trek & Cafes • Day 4: Checkout", "2"},
                {"manali-luxury", "pkg-manali", "Luxury", "Manali Himalayan Chalet", "5 Days / 4 Nights", "₹18,999", "Luxury Mountain Spa Chalet", "Flight to Kullu/Chandigarh + Private SUV", "Rohtang Pass, Private Bonfire, Naggar Castle", "Day 1: Scenic SUV Transfer • Day 2: Rohtang Snow Tour • Day 3: Solang Gondola • Day 4: Naggar Heritage & Spa • Day 5: Departure", "3"},
                // Jaipur plans
                {"jaipur-budget", "pkg-jaipur", "Budget", "Jaipur Pink City Express", "2 Days / 1 Night", "₹3,999", "Heritage Hostel / Budget Inn", "Express Train / AC Bus", "Hawa Mahal, City Palace, Bapu Bazaar", "Day 1: Pink City Walk & Hawa Mahal • Day 2: Amber Fort & Bazaar Shopping", "1"},
                {"jaipur-classic", "pkg-jaipur", "Classic", "Jaipur Royal Heritage", "3 Days / 2 Nights", "₹7,499", "3-Star Boutique Haveli", "Shatabdi / Vande Bharat Chair Car", "Amber Fort, Jantar Mantar, Nahargarh Sunset", "Day 1: Hawa Mahal & Chokhi Dhani • Day 2: Amber & Jal Mahal • Day 3: City Palace & Departure", "2"},
                {"jaipur-luxury", "pkg-jaipur", "Luxury", "Jaipur Palace Royalty", "4 Days / 3 Nights", "₹14,999", "4-Star Heritage Palace Hotel", "Flight + Chauffeur Sedan", "Hot Air Balloon / Private Fort Guide, Royal Dining", "Day 1: Palace Welcome • Day 2: Amber Elephant/Jeep & Nahargarh • Day 3: Artisans & Museum • Day 4: Airport Drop", "3"},
                // Kerala plans
                {"kerala-budget", "pkg-kerala", "Budget", "Kerala Backwater Glimpse", "3 Days / 2 Nights", "₹7,999", "Lakeside Homestay + Day Shikara", "AC Bus / Sleeper Train to Kochi", "Fort Kochi, Alleppey Canals, Marine Drive", "Day 1: Fort Kochi Heritage • Day 2: Alleppey Backwater Cruise • Day 3: Local Spice Market & Return", "1"},
                {"kerala-classic", "pkg-kerala", "Classic", "Kerala Hills & Houseboat", "4 Days / 3 Nights", "₹13,499", "Munnar Hill Resort + AC Houseboat", "3AC Train + Private Sedan Transfers", "Munnar Tea Estates, Alleppey Overnight Houseboat", "Day 1: Drive to Munnar • Day 2: Tea Museum & Echo Point • Day 3: Alleppey Houseboat Stay • Day 4: Kochi Drop", "2"},
                {"kerala-luxury", "pkg-kerala", "Luxury", "Kerala Grand Malabar", "6 Days / 5 Nights", "₹22,999", "5-Star Tea Estate Villa & Premium Houseboat", "Flight to Kochi + Private Innova", "Munnar, Thekkady Safari, Alleppey, Varkala Cliff", "Day 1: Kochi • Day 2-3: Munnar & Periyar • Day 4: Luxury Houseboat • Day 5: Varkala Sunset • Day 6: Departure", "3"},
                // Varanasi plans
                {"varanasi-budget", "pkg-varanasi", "Budget", "Varanasi Ghats & Aarti", "2 Days / 1 Night", "₹4,499", "Clean Ghat-Side Guesthouse", "Overnight Express Train / AC Bus", "Dashashwamedh Ghat, Kashi Vishwanath, Boat Ride", "Day 1: Temple Darshan & Evening Ganga Aarti • Day 2: Sunrise Boat Ride & Checkout", "1"},
                {"varanasi-classic", "pkg-varanasi", "Classic", "Varanasi Spiritual Heritage", "3 Days / 2 Nights", "₹7,999", "3-Star Riverfront Heritage Stay", "Vande Bharat / 3AC Train", "Sunrise Boat, Sarnath Stupa, Ramnagar Fort", "Day 1: Assi Ghat & Evening Aarti • Day 2: Sunrise Boat & Sarnath Tour • Day 3: Silk Weaving & Departure", "2"},
                {"varanasi-luxury", "pkg-varanasi", "Luxury", "Varanasi Royal River Retreat", "4 Days / 3 Nights", "₹14,499", "Boutique Haveli overlooking Ganges", "Direct Flight + Private Cab & Guide", "Private Bajra Boat, Classical Music, Sarnath", "Day 1: VIP Aarti View • Day 2: Private Dawn Cruise & Temples • Day 3: Sarnath & Ramnagar • Day 4: Airport Transfer", "3"},
                // Ooty plans
                {"ooty-budget", "pkg-ooty", "Budget", "Ooty Hill Weekend", "2 Days / 1 Night", "₹4,799", "Hilltop Standard Lodge", "Overnight AC Bus from Bengaluru/Chennai", "Botanical Gardens, Ooty Lake, Tea Factory", "Day 1: Gardens & Ooty Lake Boating • Day 2: Doddabetta Peak & Return", "1"},
                {"ooty-classic", "pkg-ooty", "Classic", "Ooty & Coonoor Toy Train", "3 Days / 2 Nights", "₹8,499", "3-Star Valley View Resort", "Toy Train Ticket + Local Cab", "Nilgiri Toy Train, Pykara Falls, Sim's Park", "Day 1: Arrival & Rose Garden • Day 2: Coonoor Toy Train & Dolphin's Nose • Day 3: Pykara Lake & Departure", "2"},
                {"ooty-luxury", "pkg-ooty", "Luxury", "Ooty Colonial Bungalow Stay", "4 Days / 3 Nights", "₹14,999", "Heritage Tea Estate Bungalow", "Flight to Coimbatore + Private SUV", "Private Tea Tasting, Mudumalai Drive, Doddabetta", "Day 1: Scenic Drive & Bungalow High Tea • Day 2: Toy Train First Class • Day 3: Pykara & Pine Forests • Day 4: Drop", "3"},
                // Agra plans
                {"agra-budget", "pkg-agra", "Budget", "Agra Taj Day & Night", "2 Days / 1 Night", "₹3,499", "Clean Budget Hotel near Taj East Gate", "Express Train / Yamuna Expressway Bus", "Taj Mahal Sunrise, Agra Fort, Sadar Bazaar", "Day 1: Agra Fort & Mehtab Bagh Sunset • Day 2: Sunrise Taj Mahal & Departure", "1"},
                {"agra-classic", "pkg-agra", "Classic", "Agra Mughal Wonder", "3 Days / 2 Nights", "₹6,999", "3-Star Hotel with Rooftop Taj View", "Gatimaan / Shatabdi Express Train", "Taj Mahal, Agra Fort, Fatehpur Sikri", "Day 1: Arrival & Itmad-ud-Daulah • Day 2: Sunrise Taj & Agra Fort • Day 3: Fatehpur Sikri & Return", "2"},
                {"agra-luxury", "pkg-agra", "Luxury", "Agra Imperial Taj Stay", "3 Days / 2 Nights", "₹13,999", "5-Star Taj-View Luxury Hotel", "Flight/Executive Train + Private Chauffeur", "Private Historian Guide, Fatehpur Sikri, Fine Dining", "Day 1: Arrival & Sunset Mehtab Bagh • Day 2: Guided Taj Sunrise & Mughal Heritage • Day 3: Sikri & Drop", "3"},
                // Darjeeling plans
                {"darjeeling-budget", "pkg-darjeeling", "Budget", "Darjeeling Ridge Escape", "3 Days / 2 Nights", "₹6,299", "Cozy Mall Road Guesthouse", "Train to NJP + Shared Sumo/Cab", "Tiger Hill, Batasia Loop, Chowrasta Mall", "Day 1: Arrival & Mall Walk • Day 2: Tiger Hill Dawn & Monasteries • Day 3: Tea Garden & Return", "1"},
                {"darjeeling-classic", "pkg-darjeeling", "Classic", "Darjeeling Tea & Toy Train", "4 Days / 3 Nights", "₹10,499", "3-Star Kanchenjunga View Hotel", "3AC Train to NJP + Private Cab + Joy Ride", "Himalayan Toy Train, Happy Valley Tea Estate, Zoo", "Day 1: NJP Pickup • Day 2: Tiger Hill & Toy Train Joy Ride • Day 3: Tea Estate & Mirik Lake • Day 4: Drop", "2"},
                {"darjeeling-luxury", "pkg-darjeeling", "Luxury", "Darjeeling Heritage Tea Retreat", "5 Days / 4 Nights", "₹17,999", "Boutique Tea Estate Heritage Resort", "Flight to Bagdogra + Private SUV", "Private Tea Sommelier Session, Kalimpong Day Trip", "Day 1: Bagdogra Transfer • Day 2: Sunrise & Joy Train • Day 3: Tea Bungalow Experience • Day 4: Kalimpong Views • Day 5: Drop", "3"}
            };

            try (PreparedStatement p = c.prepareStatement(
                    "INSERT OR REPLACE INTO package_plans(id,package_id,tier,title,days,price,stay,transport,highlights,itinerary_summary,plan_order) VALUES(?,?,?,?,?,?,?,?,?,?,?)")) {
                for (String[] r : planRows) {
                    p.setString(1, r[0]);
                    p.setString(2, r[1]);
                    p.setString(3, r[2]);
                    p.setString(4, r[3]);
                    p.setString(5, r[4]);
                    p.setString(6, r[5]);
                    p.setString(7, r[6]);
                    p.setString(8, r[7]);
                    p.setString(9, r[8]);
                    p.setString(10, r[9]);
                    p.setInt(11, Integer.parseInt(r[10]));
                    p.addBatch();
                }
                p.executeBatch();
            }

            c.commit();
        } catch (SQLException e) {
            c.rollback();
            throw e;
        } finally {
            c.setAutoCommit(autoCommit);
        }
    }

    private static void loadSessions() throws SQLException {
        try (Connection c = connect();
             Statement s = c.createStatement();
             ResultSet rs = s.executeQuery("SELECT token, email FROM sessions")) {
            while (rs.next()) {
                SESSIONS.put(rs.getString("token"), rs.getString("email"));
            }
        }
    }

    private static void handleApi(HttpExchange ex) throws IOException {
        ex.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
        ex.getResponseHeaders().set("Access-Control-Allow-Headers", "Content-Type, Authorization");
        ex.getResponseHeaders().set("Access-Control-Allow-Methods", "GET, POST, DELETE, OPTIONS");
        if (ex.getRequestMethod().equalsIgnoreCase("OPTIONS")) {
            ex.sendResponseHeaders(204, -1);
            return;
        }

        String path = ex.getRequestURI().getPath();
        String method = ex.getRequestMethod().toUpperCase(Locale.ROOT);
        Map<String, String> form = readForm(ex);

        try {
            if (path.equals("/api/health") && method.equals("GET")) {
                checkDatabaseHealth(ex);
                return;
            }
            if (path.equals("/api/destinations") && method.equals("GET")) {
                sendJson(ex, 200, obj("items", getDestinations()));
                return;
            }
            if (path.matches("/api/destinations/[^/]+") && method.equals("GET")) {
                String destId = path.substring("/api/destinations/".length());
                Map<String, Object> dest = getDestinationById(destId);
                if (dest == null) {
                    sendJson(ex, 404, obj("message", "Destination not found."));
                } else {
                    sendJson(ex, 200, obj("item", dest));
                }
                return;
            }
            if (path.equals("/api/packages") && method.equals("GET")) {
                sendJson(ex, 200, obj("items", getPackages()));
                return;
            }
            if (path.equals("/api/register") && method.equals("POST")) {
                register(ex, form);
                return;
            }
            if (path.equals("/api/login") && method.equals("POST")) {
                login(ex, form);
                return;
            }
            if (path.equals("/api/logout") && method.equals("POST")) {
                String tok = token(ex);
                SESSIONS.remove(tok);
                removeSession(tok);
                sendJson(ex, 200, obj("message", "Logged out"));
                return;
            }

            String email = authenticatedEmail(ex);
            if (email == null) {
                sendJson(ex, 401, obj("message", "Please log in to continue."));
                return;
            }

            if (path.equals("/api/profile") && method.equals("GET")) {
                sendJson(ex, 200, obj("user", getUser(email)));
                return;
            }
            if (path.equals("/api/profile") && method.equals("POST")) {
                updateProfile(ex, form, email);
                return;
            }
            if (path.equals("/api/trips") && method.equals("GET")) {
                sendJson(ex, 200, obj("items", getTrips(email)));
                return;
            }
            if (path.equals("/api/trips") && method.equals("POST")) {
                saveTrip(ex, form, email);
                return;
            }
            if (path.equals("/api/bookings") && method.equals("GET")) {
                sendJson(ex, 200, obj("items", getBookings(email)));
                return;
            }
            if (path.equals("/api/bookings") && method.equals("POST")) {
                saveBooking(ex, form, email);
                return;
            }
            if (path.equals("/api/itinerary") && method.equals("GET")) {
                sendJson(ex, 200, obj("items", getItinerary(email)));
                return;
            }
            if (path.equals("/api/itinerary") && method.equals("POST")) {
                saveItinerary(ex, form, email);
                return;
            }
            if (method.equals("DELETE") && path.matches("/api/(trips|bookings|itinerary)/[^/]+")) {
                deleteRecord(ex, path, email);
                return;
            }
            sendJson(ex, 404, obj("message", "API endpoint not found."));
        } catch (Exception e) {
            e.printStackTrace();
            sendJson(ex, 500, obj("message", "Server error. Please try again."));
        }
    }

    private static void checkDatabaseHealth(HttpExchange ex) throws Exception {
        try (Connection c = connect();
             Statement s = c.createStatement();
             ResultSet rs = s.executeQuery("SELECT COUNT(*) FROM destinations")) {
            int count = rs.next() ? rs.getInt(1) : 0;
            sendJson(ex, 200, obj("status", "ok", "database", "connected", "engine", "SQLite", "destinationsCount", count));
        }
    }

    private static List<Map<String, Object>> getDestinations() throws SQLException {
        Map<String, List<Map<String, Object>>> placesByDest = new HashMap<>();
        try (Connection c = connect();
             Statement s = c.createStatement();
             ResultSet rs = s.executeQuery("SELECT id, destination_id, name, category, description, timing FROM famous_places ORDER BY rowid ASC")) {
            while (rs.next()) {
                String destId = rs.getString("destination_id");
                placesByDest.computeIfAbsent(destId, k -> new ArrayList<>()).add(obj(
                        "id", rs.getString("id"),
                        "name", rs.getString("name"),
                        "category", rs.getString("category"),
                        "description", rs.getString("description"),
                        "timing", rs.getString("timing")
                ));
            }
        }

        List<Map<String, Object>> list = new ArrayList<>();
        try (Connection c = connect();
             Statement s = c.createStatement();
             ResultSet rs = s.executeQuery("SELECT id, name, region, image, description, best_time FROM destinations ORDER BY display_order ASC")) {
            while (rs.next()) {
                String id = rs.getString("id");
                list.add(obj(
                        "id", id,
                        "name", rs.getString("name"),
                        "region", rs.getString("region"),
                        "image", rs.getString("image"),
                        "description", rs.getString("description"),
                        "bestTime", rs.getString("best_time"),
                        "famousPlaces", placesByDest.getOrDefault(id, Collections.emptyList())
                ));
            }
        }
        return list;
    }

    private static Map<String, Object> getDestinationById(String id) throws SQLException {
        for (Map<String, Object> dest : getDestinations()) {
            if (id.equalsIgnoreCase(String.valueOf(dest.get("id"))) || id.equalsIgnoreCase(String.valueOf(dest.get("name")))) {
                return dest;
            }
        }
        return null;
    }

    private static List<Map<String, Object>> getPackages() throws SQLException {
        Map<String, List<Map<String, Object>>> plansByPkg = new HashMap<>();
        try (Connection c = connect();
             Statement s = c.createStatement();
             ResultSet rs = s.executeQuery("SELECT id, package_id, tier, title, days, price, stay, transport, highlights, itinerary_summary FROM package_plans ORDER BY plan_order ASC")) {
            while (rs.next()) {
                String pkgId = rs.getString("package_id");
                plansByPkg.computeIfAbsent(pkgId, k -> new ArrayList<>()).add(obj(
                        "id", rs.getString("id"),
                        "tier", rs.getString("tier"),
                        "title", rs.getString("title"),
                        "days", rs.getString("days"),
                        "price", rs.getString("price"),
                        "stay", rs.getString("stay"),
                        "transport", rs.getString("transport"),
                        "highlights", rs.getString("highlights"),
                        "itinerarySummary", rs.getString("itinerary_summary")
                ));
            }
        }

        List<Map<String, Object>> list = new ArrayList<>();
        try (Connection c = connect();
             Statement s = c.createStatement();
             ResultSet rs = s.executeQuery("SELECT id, destination_id, destination, name, tag, days, price, description FROM packages ORDER BY rowid ASC")) {
            while (rs.next()) {
                String id = rs.getString("id");
                list.add(obj(
                        "id", id,
                        "destinationId", rs.getString("destination_id"),
                        "destination", rs.getString("destination"),
                        "name", rs.getString("name"),
                        "tag", rs.getString("tag"),
                        "days", rs.getString("days"),
                        "price", rs.getString("price"),
                        "description", rs.getString("description"),
                        "plans", plansByPkg.getOrDefault(id, Collections.emptyList())
                ));
            }
        }
        return list;
    }

    private static void register(HttpExchange ex, Map<String, String> f) throws Exception {
        String name = f.getOrDefault("name", "").trim();
        String email = f.getOrDefault("email", "").trim().toLowerCase(Locale.ROOT);
        String password = f.getOrDefault("password", "");
        if (name.isEmpty() || !email.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$") || password.length() < 6) {
            sendJson(ex, 400, obj("message", "Enter your name, a valid email and a password with at least 6 characters."));
            return;
        }
        String hash = hashPassword(password);
        try (Connection c = connect();
             PreparedStatement p = c.prepareStatement("INSERT INTO users(email,name,password_hash,phone) VALUES(?,?,?,'')")) {
            p.setString(1, email);
            p.setString(2, name);
            p.setString(3, hash);
            p.executeUpdate();
        } catch (SQLException e) {
            if (e.getMessage() != null && e.getMessage().toLowerCase(Locale.ROOT).contains("unique")) {
                sendJson(ex, 409, obj("message", "An account with this email already exists."));
                return;
            }
            throw e;
        }
        String t = createSession(email);
        sendJson(ex, 201, obj("token", t, "user", getUser(email)));
    }

    private static void login(HttpExchange ex, Map<String, String> f) throws Exception {
        String email = f.getOrDefault("email", "").trim().toLowerCase(Locale.ROOT);
        String password = f.getOrDefault("password", "");
        String stored = null;
        try (Connection c = connect();
             PreparedStatement p = c.prepareStatement("SELECT password_hash FROM users WHERE email=?")) {
            p.setString(1, email);
            try (ResultSet r = p.executeQuery()) {
                if (r.next()) stored = r.getString(1);
            }
        }
        if (stored == null || !verifyPassword(password, stored)) {
            sendJson(ex, 401, obj("message", "Email or password is incorrect."));
            return;
        }
        String t = createSession(email);
        sendJson(ex, 200, obj("token", t, "user", getUser(email)));
    }

    private static String createSession(String email) throws SQLException {
        String t = newToken();
        SESSIONS.put(t, email);
        try (Connection c = connect();
             PreparedStatement p = c.prepareStatement("INSERT OR REPLACE INTO sessions(token,email,created_at) VALUES(?,?,?)")) {
            p.setString(1, t);
            p.setString(2, email);
            p.setString(3, java.time.Instant.now().toString());
            p.executeUpdate();
        }
        return t;
    }

    private static void removeSession(String token) {
        if (token == null || token.isEmpty()) return;
        try (Connection c = connect();
             PreparedStatement p = c.prepareStatement("DELETE FROM sessions WHERE token=?")) {
            p.setString(1, token);
            p.executeUpdate();
        } catch (SQLException ignored) {
        }
    }

    private static Map<String, Object> getUser(String email) throws SQLException {
        try (Connection c = connect();
             PreparedStatement p = c.prepareStatement("SELECT name,email,phone FROM users WHERE email=?")) {
            p.setString(1, email);
            try (ResultSet r = p.executeQuery()) {
                if (r.next()) {
                    return obj("name", r.getString("name"), "email", r.getString("email"), "phone", r.getString("phone"));
                }
            }
        }
        return obj("email", email);
    }

    private static void updateProfile(HttpExchange ex, Map<String, String> f, String email) throws Exception {
        String name = f.getOrDefault("name", "").trim();
        String phone = f.getOrDefault("phone", "").trim();
        if (name.isEmpty()) {
            sendJson(ex, 400, obj("message", "Name is required."));
            return;
        }
        try (Connection c = connect();
             PreparedStatement p = c.prepareStatement("UPDATE users SET name=?,phone=? WHERE email=?")) {
            p.setString(1, name);
            p.setString(2, phone);
            p.setString(3, email);
            p.executeUpdate();
        }
        sendJson(ex, 200, obj("user", getUser(email)));
    }

    private static void saveTrip(HttpExchange ex, Map<String, String> f, String email) throws Exception {
        String fromCity = f.getOrDefault("from", f.getOrDefault("fromCity", "")).trim();
        String destination = f.getOrDefault("destination", "").trim();
        String start = f.getOrDefault("startDate", "").trim();
        String end = f.getOrDefault("endDate", "").trim();
        if (destination.isEmpty() || start.isEmpty() || end.isEmpty()) {
            sendJson(ex, 400, obj("message", "Destination and travel dates are required."));
            return;
        }
        if (!fromCity.isEmpty() && fromCity.equalsIgnoreCase(destination)) {
            sendJson(ex, 400, obj("message", "Departure city and destination must be different."));
            return;
        }
        if (end.compareTo(start) < 0) {
            sendJson(ex, 400, obj("message", "End date must be after start date."));
            return;
        }
        int travellers;
        try {
            travellers = Integer.parseInt(f.getOrDefault("travellers", "1"));
            if (travellers < 1 || travellers > 20) throw new IllegalArgumentException();
        } catch (Exception e) {
            sendJson(ex, 400, obj("message", "Travellers must be between 1 and 20."));
            return;
        }
        String id = UUID.randomUUID().toString();
        String style = f.getOrDefault("travelStyle", "Relaxing");
        String notes = f.getOrDefault("notes", "");
        try (Connection c = connect();
             PreparedStatement p = c.prepareStatement(
                     "INSERT INTO trips(id,email,from_city,destination,start_date,end_date,travellers,travel_style,notes) VALUES(?,?,?,?,?,?,?,?,?)")) {
            p.setString(1, id);
            p.setString(2, email);
            p.setString(3, fromCity);
            p.setString(4, destination);
            p.setString(5, start);
            p.setString(6, end);
            p.setInt(7, travellers);
            p.setString(8, style);
            p.setString(9, notes);
            p.executeUpdate();
        }
        sendJson(ex, 201, obj("item", obj(
                "id", id,
                "fromCity", fromCity,
                "destination", destination,
                "startDate", start,
                "endDate", end,
                "travellers", travellers,
                "travelStyle", style,
                "notes", notes
        )));
    }

    private static List<Map<String, Object>> getTrips(String email) throws SQLException {
        List<Map<String, Object>> a = new ArrayList<>();
        try (Connection c = connect();
             PreparedStatement p = c.prepareStatement("SELECT * FROM trips WHERE email=? ORDER BY rowid DESC")) {
            p.setString(1, email);
            try (ResultSet r = p.executeQuery()) {
                while (r.next()) {
                    a.add(obj(
                            "id", r.getString("id"),
                            "fromCity", safeStr(r.getString("from_city")),
                            "destination", r.getString("destination"),
                            "startDate", r.getString("start_date"),
                            "endDate", r.getString("end_date"),
                            "travellers", r.getInt("travellers"),
                            "travelStyle", safeStr(r.getString("travel_style")),
                            "notes", safeStr(r.getString("notes"))
                    ));
                }
            }
        }
        return a;
    }

    private static void saveBooking(HttpExchange ex, Map<String, String> f, String email) throws Exception {
        String service = f.getOrDefault("service", "").trim();
        if (service.isEmpty()) {
            sendJson(ex, 400, obj("message", "Please enter a service name."));
            return;
        }
        String category = f.getOrDefault("category", "General").trim();
        if (category.isEmpty()) category = "General";
        String destination = f.getOrDefault("destination", "").trim();
        String travelDate = f.getOrDefault("travelDate", "").trim();
        String details = f.getOrDefault("details", "").trim();
        String amount = f.getOrDefault("amount", "").trim();
        String status = f.getOrDefault("status", "Confirmed (Demo)").trim();
        if (status.isEmpty()) status = "Confirmed (Demo)";
        String reference = f.getOrDefault("reference", "").trim();
        if (reference.isEmpty()) {
            reference = generateBookingRef(category);
        }

        String id = UUID.randomUUID().toString();
        String date = java.time.LocalDate.now().toString();
        try (Connection c = connect();
             PreparedStatement p = c.prepareStatement(
                     "INSERT INTO bookings(id,email,service,category,destination,travel_date,details,amount,status,reference,created_at) VALUES(?,?,?,?,?,?,?,?,?,?,?)")) {
            p.setString(1, id);
            p.setString(2, email);
            p.setString(3, service);
            p.setString(4, category);
            p.setString(5, destination);
            p.setString(6, travelDate);
            p.setString(7, details);
            p.setString(8, amount);
            p.setString(9, status);
            p.setString(10, reference);
            p.setString(11, date);
            p.executeUpdate();
        }
        sendJson(ex, 201, obj("item", obj(
                "id", id,
                "service", service,
                "category", category,
                "destination", destination,
                "travelDate", travelDate,
                "details", details,
                "amount", amount,
                "status", status,
                "reference", reference,
                "createdAt", date
        )));
    }

    private static String generateBookingRef(String category) {
        String code;
        switch (category.toLowerCase(Locale.ROOT)) {
            case "room":
            case "hotel":
                code = "RM";
                break;
            case "bus":
                code = "BUS";
                break;
            case "flight":
                code = "FLT";
                break;
            case "train":
                code = "TRN";
                break;
            case "package":
                code = "PKG";
                break;
            default:
                code = "TM";
                break;
        }
        int num = 1000 + RANDOM.nextInt(9000);
        return "TM-" + code + "-" + num;
    }

    private static List<Map<String, Object>> getBookings(String email) throws SQLException {
        List<Map<String, Object>> a = new ArrayList<>();
        try (Connection c = connect();
             PreparedStatement p = c.prepareStatement("SELECT * FROM bookings WHERE email=? ORDER BY rowid DESC")) {
            p.setString(1, email);
            try (ResultSet r = p.executeQuery()) {
                while (r.next()) {
                    a.add(obj(
                            "id", r.getString("id"),
                            "service", r.getString("service"),
                            "category", safeStr(r.getString("category"), "General"),
                            "destination", safeStr(r.getString("destination")),
                            "travelDate", safeStr(r.getString("travel_date")),
                            "details", safeStr(r.getString("details")),
                            "amount", safeStr(r.getString("amount")),
                            "status", safeStr(r.getString("status"), "Confirmed (Demo)"),
                            "reference", safeStr(r.getString("reference")),
                            "createdAt", r.getString("created_at")
                    ));
                }
            }
        }
        return a;
    }

    private static void saveItinerary(HttpExchange ex, Map<String, String> f, String email) throws Exception {
        String day = f.getOrDefault("day", "").trim();
        String activity = f.getOrDefault("activity", "").trim();
        if (day.isEmpty() || activity.isEmpty()) {
            sendJson(ex, 400, obj("message", "Day and activity are required."));
            return;
        }
        String id = UUID.randomUUID().toString();
        try (Connection c = connect();
             PreparedStatement p = c.prepareStatement("INSERT INTO itinerary(id,email,day,activity) VALUES(?,?,?,?)")) {
            p.setString(1, id);
            p.setString(2, email);
            p.setString(3, day);
            p.setString(4, activity);
            p.executeUpdate();
        }
        sendJson(ex, 201, obj("item", obj("id", id, "day", day, "activity", activity)));
    }

    private static List<Map<String, Object>> getItinerary(String email) throws SQLException {
        List<Map<String, Object>> a = new ArrayList<>();
        try (Connection c = connect();
             PreparedStatement p = c.prepareStatement("SELECT * FROM itinerary WHERE email=? ORDER BY rowid DESC")) {
            p.setString(1, email);
            try (ResultSet r = p.executeQuery()) {
                while (r.next()) {
                    a.add(obj(
                            "id", r.getString("id"),
                            "day", r.getString("day"),
                            "activity", r.getString("activity")
                    ));
                }
            }
        }
        return a;
    }

    private static void deleteRecord(HttpExchange ex, String path, String email) throws Exception {
        String[] parts = path.split("/");
        String table = parts[2].equals("trips") ? "trips" : parts[2].equals("bookings") ? "bookings" : "itinerary";
        try (Connection c = connect();
             PreparedStatement p = c.prepareStatement("DELETE FROM " + table + " WHERE id=? AND email=?")) {
            p.setString(1, parts[3]);
            p.setString(2, email);
            if (p.executeUpdate() == 0) {
                sendJson(ex, 404, obj("message", "Record not found."));
                return;
            }
        }
        sendJson(ex, 200, obj("message", "Removed"));
    }

    private static String safeStr(String s) {
        return s == null ? "" : s;
    }

    private static String safeStr(String s, String fallback) {
        return (s == null || s.isEmpty()) ? fallback : s;
    }

    private static String token(HttpExchange ex) {
        String h = ex.getRequestHeaders().getFirst("Authorization");
        return h != null && h.startsWith("Bearer ") ? h.substring(7) : "";
    }

    private static String authenticatedEmail(HttpExchange ex) {
        String t = token(ex);
        if (t.isEmpty()) return null;
        String email = SESSIONS.get(t);
        if (email != null) return email;
        try (Connection c = connect();
             PreparedStatement p = c.prepareStatement("SELECT email FROM sessions WHERE token=?")) {
            p.setString(1, t);
            try (ResultSet rs = p.executeQuery()) {
                if (rs.next()) {
                    email = rs.getString("email");
                    SESSIONS.put(t, email);
                    return email;
                }
            }
        } catch (SQLException ignored) {
        }
        return null;
    }

    private static String newToken() {
        byte[] b = new byte[32];
        RANDOM.nextBytes(b);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }

    private static String hashPassword(String password) throws Exception {
        byte[] salt = new byte[16];
        RANDOM.nextBytes(salt);
        PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, 120000, 256);
        byte[] hash = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        spec.clearPassword();
        return Base64.getEncoder().encodeToString(salt) + ":" + Base64.getEncoder().encodeToString(hash);
    }

    private static boolean verifyPassword(String password, String stored) throws Exception {
        String[] p = stored.split(":");
        if (p.length != 2) return false;
        byte[] salt = Base64.getDecoder().decode(p[0]);
        byte[] expected = Base64.getDecoder().decode(p[1]);
        PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, 120000, 256);
        byte[] actual = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        spec.clearPassword();
        return MessageDigest.isEqual(expected, actual);
    }

    private static Map<String, String> readForm(HttpExchange ex) throws IOException {
        String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        Map<String, String> map = new HashMap<>();
        for (String pair : body.split("&")) {
            if (pair.isEmpty()) continue;
            String[] p = pair.split("=", 2);
            map.put(URLDecoder.decode(p[0], StandardCharsets.UTF_8),
                    p.length > 1 ? URLDecoder.decode(p[1], StandardCharsets.UTF_8) : "");
        }
        return map;
    }

    private static void serveWebsite(HttpExchange ex) throws IOException {
        String path = ex.getRequestURI().getPath();
        if (path.equals("/")) path = "/index.html";
        Path root = Paths.get("public").toAbsolutePath().normalize();
        Path file = root.resolve(path.substring(1)).normalize();
        if (!file.startsWith(root) || !Files.isRegularFile(file)) {
            byte[] b = "Not found".getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(404, b.length);
            ex.getResponseBody().write(b);
            ex.close();
            return;
        }
        String lower = file.toString().toLowerCase(Locale.ROOT);
        String type = lower.endsWith(".css") ? "text/css; charset=utf-8"
                : lower.endsWith(".js") ? "application/javascript; charset=utf-8"
                : lower.endsWith(".svg") ? "image/svg+xml"
                : lower.endsWith(".png") ? "image/png"
                : lower.endsWith(".jpg") || lower.endsWith(".jpeg") ? "image/jpeg"
                : lower.endsWith(".json") ? "application/json; charset=utf-8"
                : "text/html; charset=utf-8";
        byte[] b = Files.readAllBytes(file);
        ex.getResponseHeaders().set("Content-Type", type);
        ex.getResponseHeaders().set("Cache-Control", "no-cache");
        ex.sendResponseHeaders(200, b.length);
        ex.getResponseBody().write(b);
        ex.close();
    }

    private static void sendJson(HttpExchange ex, int status, Object data) throws IOException {
        byte[] b = toJson(data).getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        ex.sendResponseHeaders(status, b.length);
        ex.getResponseBody().write(b);
        ex.close();
    }

    private static Map<String, Object> obj(Object... pairs) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            m.put(String.valueOf(pairs[i]), pairs[i + 1]);
        }
        return m;
    }

    private static String toJson(Object v) {
        if (v == null) return "null";
        if (v instanceof String || v instanceof Character) return "\"" + escape(String.valueOf(v)) + "\"";
        if (v instanceof Number || v instanceof Boolean) return v.toString();
        if (v instanceof Map) {
            StringJoiner j = new StringJoiner(",", "{", "}");
            ((Map<?, ?>) v).forEach((k, x) -> j.add(toJson(String.valueOf(k)) + ":" + toJson(x)));
            return j.toString();
        }
        if (v instanceof Iterable) {
            StringJoiner j = new StringJoiner(",", "[", "]");
            for (Object x : (Iterable<?>) v) j.add(toJson(x));
            return j.toString();
        }
        return toJson(String.valueOf(v));
    }

    private static String escape(String s) {
        return s.replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\r", "\\r")
                .replace("\t", "\\t");
    }
}
