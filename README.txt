TRAVEL MATE - JAVA COLLEGE MINI PROJECT
=======================================

TECHNOLOGIES
- Frontend: HTML, CSS, JavaScript
- Backend: Core Java (built-in com.sun.net.httpserver.HttpServer)
- Database: SQLite (travelmate.db) via sqlite-jdbc-3.55.0.0.jar

REQUIREMENTS
- JDK 17 or newer (tested on JDK 21)
- A web browser
- Internet connection for Google Fonts and online destination photos

HOW TO RUN ON WINDOWS
1. Open the travel-mate folder.
2. Double-click run.bat.
3. Wait until the terminal says:
   Travel Mate is running at http://localhost:8081
   SQLite database connected: travelmate.db
4. Open http://localhost:8081 in Chrome or Edge.
5. Press Ctrl+C in the terminal to stop the server.

HOW TO RUN FROM TERMINAL / VS CODE
1. cd travel-mate
2. javac -cp ".;lib\sqlite-jdbc-3.55.0.0.jar" Main.java
3. java -cp ".;lib\sqlite-jdbc-3.55.0.0.jar" Main
4. Open http://localhost:8081 in your browser.

FEATURES
- Explore Destinations: Click any destination (Goa, Manali, Jaipur, Kerala, Varanasi, Ooty, Agra, Darjeeling) to see its famous and related places, add spots to your itinerary, or make quick demo bookings.
- Travel Packages: Filter packages by destination, compare 3 curated plans per destination (Budget, Classic, Luxury), and confirm demo Room, Bus, Flight, Train, or complete Package bookings.
- Trip Planner: Plan custom trips with From city, Destination, dates, travellers, and travel style.
- User Accounts & Persistence: Registration, PBKDF2 password hashing, persistent sessions, saved trips, demo bookings with auto-generated TM-* references, itinerary builder, and profile management stored in SQLite (travelmate.db).
