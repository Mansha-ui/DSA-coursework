import java.awt.*;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import javax.swing.*;
import javax.swing.table.*;

public class question5b extends JFrame {

    private static final String API_KEY = System.getenv("WEATHER_API_KEY");

    private static final String BASE_URL =
            "https://api.openweathermap.org/data/2.5/weather?q=%s&appid=%s&units=metric";

    private static final String[][] CITIES = {
            {"Kathmandu","🏔"},
            {"Pokhara","🌊"},
            {"Biratnagar","🌿"},
            {"Nepalgunj","☀"},
            {"Dhangadhi","🌾"},
    };

    // UI COLORS
    private static final Color BG_COLOR = new Color(30,34,45);
    private static final Color PANEL_COLOR = new Color(40,45,60);
    private static final Color ACCENT = new Color(90,150,255);
    private static final Color TEXT_COLOR = new Color(230,230,235);
    private static final Color SUCCESS = new Color(80,200,120);

    static class WeatherData {
        String city, emoji, condition;
        double temp, feelsLike, humidity, pressure, windSpeed;
        int visibility;
        long fetchTimeMs;
        boolean success;
        String error;

        WeatherData(String city,String emoji){
            this.city=city;
            this.emoji=emoji;
        }
    }

    private JButton btnFetch,btnClear;
    private JLabel lblStatus,lblSeqTime,lblParTime,lblSpeedup;
    private JProgressBar progressBar;
    private JTable table;
    private DefaultTableModel tableModel;
    private JTextArea txaLog;
    private ChartPanel chartPanel;
    private JTabbedPane tabs;

    private final ConcurrentHashMap<String,WeatherData> results=new ConcurrentHashMap<>();
    private final AtomicInteger completedCount=new AtomicInteger(0);
    private final Object tableLock=new Object();

    private long seqLatency=0,parLatency=0;

    public question5b(){
        super("Weather Collector - Nepal");

        setDefaultCloseOperation(EXIT_ON_CLOSE);
        setSize(1050,700);
        setLocationRelativeTo(null);
        setLayout(new BorderLayout());

        getContentPane().setBackground(BG_COLOR);

        add(buildHeader(),BorderLayout.NORTH);
        add(buildTabs(),BorderLayout.CENTER);
        add(buildStatus(),BorderLayout.SOUTH);
    }

    private JPanel buildHeader(){

        JPanel p=new JPanel(new BorderLayout());
        p.setBackground(PANEL_COLOR);
        p.setBorder(BorderFactory.createEmptyBorder(15,20,15,20));

        JLabel title=new JLabel("🌤 Multi-threaded Weather Collector");
        title.setFont(new Font("Segoe UI",Font.BOLD,20));
        title.setForeground(TEXT_COLOR);

        JPanel btns=new JPanel(new FlowLayout(FlowLayout.RIGHT));
        btns.setOpaque(false);

        btnFetch=makeBtn("Fetch Weather",ACCENT);
        btnClear=makeBtn("Clear",new Color(130,130,150));

        btnFetch.addActionListener(e->startFetching());
        btnClear.addActionListener(e->clearAll());

        btns.add(btnFetch);
        btns.add(btnClear);

        p.add(title,BorderLayout.WEST);
        p.add(btns,BorderLayout.EAST);

        return p;
    }

    private JTabbedPane buildTabs(){

        tabs=new JTabbedPane();
        tabs.setBackground(BG_COLOR);
        tabs.setForeground(TEXT_COLOR);

        tabs.addTab("Weather Data",buildWeatherTab());
        tabs.addTab("Latency Chart",buildChartTab());
        tabs.addTab("Thread Log",buildLogTab());

        return tabs;
    }

    private JPanel buildWeatherTab(){

        JPanel p=new JPanel(new BorderLayout());
        p.setBackground(BG_COLOR);
        p.setBorder(BorderFactory.createEmptyBorder(10,10,10,10));

        progressBar=new JProgressBar(0,CITIES.length);
        progressBar.setStringPainted(true);
        progressBar.setForeground(SUCCESS);
        progressBar.setBackground(new Color(60,65,80));

        String[] cols={"","City","Temp","Feels","Humidity","Pressure","Wind","Visibility","Condition","Fetch"};

        tableModel=new DefaultTableModel(cols,0){
            public boolean isCellEditable(int r,int c){return false;}
        };

        table=new JTable(tableModel);

        table.setBackground(new Color(45,50,65));
        table.setForeground(TEXT_COLOR);
        table.setRowHeight(30);
        table.setGridColor(new Color(70,75,95));

        JTableHeader header=table.getTableHeader();
        header.setBackground(new Color(60,65,85));
        header.setForeground(TEXT_COLOR);
        header.setFont(new Font("Segoe UI",Font.BOLD,13));

        for(String[] city:CITIES){
            tableModel.addRow(new Object[]{
                    city[1],city[0],"—","—","—","—","—","—","—","—"
            });
        }

        JPanel stats=new JPanel();
        stats.setBackground(PANEL_COLOR);

        lblSeqTime=new JLabel("Sequential: —");
        lblParTime=new JLabel("Parallel: —");
        lblSpeedup=new JLabel("Speedup: —");

        lblSeqTime.setForeground(TEXT_COLOR);
        lblParTime.setForeground(TEXT_COLOR);
        lblSpeedup.setForeground(TEXT_COLOR);

        stats.add(lblSeqTime);
        stats.add(lblParTime);
        stats.add(lblSpeedup);

        p.add(progressBar,BorderLayout.NORTH);
        p.add(new JScrollPane(table),BorderLayout.CENTER);
        p.add(stats,BorderLayout.SOUTH);

        return p;
    }

    private JPanel buildChartTab(){

        JPanel p=new JPanel(new BorderLayout());
        p.setBackground(BG_COLOR);

        chartPanel=new ChartPanel();

        p.add(chartPanel);

        return p;
    }

    private JPanel buildLogTab(){

        JPanel p=new JPanel(new BorderLayout());
        p.setBackground(BG_COLOR);

        txaLog=new JTextArea();
        txaLog.setBackground(new Color(45,50,65));
        txaLog.setForeground(TEXT_COLOR);
        txaLog.setFont(new Font("Monospaced",Font.PLAIN,12));

        p.add(new JScrollPane(txaLog));

        return p;
    }

    private JPanel buildStatus(){

        JPanel p=new JPanel(new BorderLayout());
        p.setBackground(PANEL_COLOR);
        p.setBorder(BorderFactory.createEmptyBorder(8,20,8,20));

        lblStatus=new JLabel("Ready");
        lblStatus.setForeground(TEXT_COLOR);

        JLabel info=new JLabel("API: OpenWeatherMap | Threads: 5");
        info.setForeground(new Color(180,180,190));

        p.add(lblStatus,BorderLayout.WEST);
        p.add(info,BorderLayout.EAST);

        return p;
    }

    private void startFetching(){
        btnFetch.setEnabled(false);
        completedCount.set(0);
        progressBar.setValue(0);

        new Thread(()->{

            long start=System.currentTimeMillis();

            ExecutorService executor=Executors.newFixedThreadPool(CITIES.length);

            for(String[] city:CITIES){

                executor.submit(()->{

                    WeatherData wd=new WeatherData(city[0],city[1]);

                    long t0=System.currentTimeMillis();

                    fetchWeather(wd);

                    wd.fetchTimeMs=System.currentTimeMillis()-t0;

                    results.put(wd.city,wd);

                    SwingUtilities.invokeLater(()->updateTableRow(wd));

                    int done=completedCount.incrementAndGet();

                    SwingUtilities.invokeLater(()->{
                        progressBar.setValue(done);
                        progressBar.setString(done+" / "+CITIES.length);
                    });

                });

            }

            executor.shutdown();

            try{
                executor.awaitTermination(30,TimeUnit.SECONDS);
            }catch(Exception ignored){}

            parLatency=System.currentTimeMillis()-start;

            SwingUtilities.invokeLater(()->{
                lblParTime.setText("Parallel: "+parLatency+" ms");
                btnFetch.setEnabled(true);
            });

        }).start();
    }

    private void fetchWeather(WeatherData wd){

        try{

            String urlStr=String.format(BASE_URL,
                    URLEncoder.encode(wd.city,"UTF-8"),
                    API_KEY);

            HttpURLConnection conn=(HttpURLConnection)new URL(urlStr).openConnection();

            conn.setRequestMethod("GET");

            if(conn.getResponseCode()!=200){
                simulateData(wd);
                return;
            }

            BufferedReader br=new BufferedReader(new InputStreamReader(conn.getInputStream()));

            StringBuilder sb=new StringBuilder();
            String line;

            while((line=br.readLine())!=null){
                sb.append(line);
            }

            br.close();

            parseJSON(wd,sb.toString());

            wd.success=true;

        }catch(Exception e){
            simulateData(wd);
        }
    }

    private void parseJSON(WeatherData wd,String json){

        wd.temp=parseDouble(json,"\"temp\":");
        wd.feelsLike=parseDouble(json,"\"feels_like\":");
        wd.humidity=parseDouble(json,"\"humidity\":");
        wd.pressure=parseDouble(json,"\"pressure\":");
        wd.windSpeed=parseDouble(json,"\"speed\":");
        wd.visibility=(int)parseDouble(json,"\"visibility\":");

        wd.condition="Weather";
    }

    private double parseDouble(String json,String key){

        try{

            int i=json.indexOf(key);

            if(i<0)return 0;

            int s=i+key.length();
            int e=s;

            while(e<json.length() && (Character.isDigit(json.charAt(e)) || json.charAt(e)=='.'))
                e++;

            return Double.parseDouble(json.substring(s,e));

        }catch(Exception e){
            return 0;
        }
    }

    private void simulateData(WeatherData wd){

        Random r=new Random();

        wd.temp=20+r.nextInt(10);
        wd.feelsLike=wd.temp-2;
        wd.humidity=60+r.nextInt(20);
        wd.pressure=1010+r.nextInt(10);
        wd.windSpeed=2+r.nextDouble()*4;
        wd.visibility=5000+r.nextInt(2000);
        wd.condition="Simulated";

        try{Thread.sleep(300+r.nextInt(400));}
        catch(Exception ignored){}

        wd.success=true;
    }

    private void updateTableRow(WeatherData wd){

        synchronized(tableLock){

            for(int r=0;r<tableModel.getRowCount();r++){

                if(tableModel.getValueAt(r,1).equals(wd.city)){

                    tableModel.setValueAt(String.format("%.1f°C",wd.temp),r,2);
                    tableModel.setValueAt(String.format("%.1f°C",wd.feelsLike),r,3);
                    tableModel.setValueAt(String.format("%.0f%%",wd.humidity),r,4);
                    tableModel.setValueAt(String.format("%.0fhPa",wd.pressure),r,5);
                    tableModel.setValueAt(String.format("%.1fm/s",wd.windSpeed),r,6);
                    tableModel.setValueAt(wd.visibility+"m",r,7);
                    tableModel.setValueAt(wd.condition,r,8);
                    tableModel.setValueAt(wd.fetchTimeMs+"ms",r,9);

                    break;
                }

            }

        }

    }

    static class ChartPanel extends JPanel{

        protected void paintComponent(Graphics g){
            super.paintComponent(g);

            g.setColor(Color.GRAY);
            g.drawString("Chart appears after fetch",getWidth()/2-80,getHeight()/2);
        }

    }

    private void clearAll(){

        for(int r=0;r<tableModel.getRowCount();r++)
            for(int c=2;c<tableModel.getColumnCount();c++)
                tableModel.setValueAt("—",r,c);

        txaLog.setText("");
        progressBar.setValue(0);
        progressBar.setString("Ready");

        lblStatus.setText("Cleared");
    }

    private JButton makeBtn(String text,Color color){

        JButton b=new JButton(text);

        b.setBackground(color);
        b.setForeground(Color.WHITE);

        b.setFont(new Font("Segoe UI",Font.BOLD,13));

        b.setFocusPainted(false);

        b.setBorder(BorderFactory.createEmptyBorder(8,18,8,18));

        b.setCursor(new Cursor(Cursor.HAND_CURSOR));

        return b;
    }

    public static void main(String[] args){

        try{
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        }catch(Exception ignored){}

        SwingUtilities.invokeLater(()->new question5b().setVisible(true));
    }
}