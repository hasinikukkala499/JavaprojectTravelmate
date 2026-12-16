TRAVEL MATE - JAVA COLLEGE PROJECT
==================================

TECHNOLOGIES
- HTML, CSS, JavaScript
- Core Java (built-in HttpServer)
- No MySQL, no JDBC and no text-file data storage in this stage.

REQUIREMENTS
- JDK 17 or newer recommended
- A web browser
- Internet connection for Google Fonts and the online destination photographs

HOW TO RUN ON WINDOWS
1. Extract the Travel_Mate_Project.zip folder.
2. Open the extracted travel-mate folder.
3. Double-click run.bat.
4. Wait until the terminal says: Travel Mate is running at http://localhost:8081
5. Open http://localhost:8081 in Chrome or another browser.
6. Keep the black terminal window open while using the website.
7. Press Ctrl+C in the terminal to stop the server.

HOW TO RUN FROM VS CODE TERMINAL
1. Open the travel-mate folder in VS Code.
2. Open Terminal > New Terminal.
3. Run: javac Main.java
4. Run: java Main
5. Open http://localhost:8081 in your browser.

FEATURES
- Destination gallery with online travel photographs
- Travel package suggestions
- User registration and login
- Save and view trip plans
- Booking record notes (does not book or purchase tickets)
- Itinerary activity list
- Profile details
- Responsive layout for mobile and desktop

IMPORTANT ABOUT DATA
This version uses in-memory Java collections. User accounts, trips, booking notes,
and itinerary entries are available only while the Java server is running. When you
stop/restart the server, the demo data is cleared. This is intentional: there is no
MySQL and no .txt file storage. A database can be connected in the final stage.

NOTE ABOUT WEBSITE FILES
Java reads index.html, CSS and JavaScript from the public folder to display the
website. This is normal static website serving, not saving user records to files.

DEMO ACCOUNT
Create your own account from the website using any sample email and a password
with at least 6 characters. The data is temporary and resets when the server stops.

ONLINE PHOTOS
Destination and hero photos load from Unsplash. Internet access is required.
