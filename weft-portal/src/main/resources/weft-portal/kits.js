"use strict";
// Sample journeys are always drafts. No payment, booking or account API is called.
function weftKits() {
  const catalog = [
    ["E-commerce","Fieldwork","#285744","#a6e6ba","Olive canvas tote","$48","Organic cotton · 18 L","Standard shipping · Free","Catalog","Product","Bag","Order","View tote","Add to bag","Place sample order","Order received","products, inventory and checkout"],
    ["Fintech","Ledger","#354cad","#c5cbff","Everyday account","$2,485.20","Available balance","To Sam · $35.00","Accounts","Recipient","Review","Receipt","Send money","Review payment","Simulate transfer","Transfer simulated","verified accounts, authorization and transfers"],
    ["Food delivery","Saffron","#a83c16","#ffb599","Miso ramen","$16","Sesame, mushrooms and spring onion","Delivery · 25–35 min","Menu","Dish","Basket","Tracking","See dish","Add to basket","Simulate delivery","Kitchen confirmed","menus, delivery quotes and order status"],
    ["Fitness","Stride","#00696b","#81dfdf","Morning mobility","12 min","3 rounds · No equipment","Neck rolls · 30 s   /   Lunges · 45 s","Today","Routine","Workout","Summary","View session","Start workout","Complete routine","Session complete","workout plans and activity history"],
    ["Social","Circle","#91356b","#ffaada","Studio group","8 members","Maya shared a weekend photo walk","Maya · Meet by the station at nine?","Feed","Group","Conversation","Replies","View group","Read messages","Reply with a wave","Wave sent","profiles, group membership and messages"],
    ["Travel","Harbour","#38527d","#b5d2ff","Lisbon courtyard","€228","Two nights · Garden studio","14–16 June · 2 guests","Explore","Stay","Booking","Itinerary","View stay","Check dates","Simulate booking","Stay reserved","availability, rates and reservations"]
  ];
  const recipes = new Map();
  kitCollections().forEach(([category,light,dark,route,actions,prompt,bindings,entries],group)=>{
    const steps = route.split(" ");
    entries.split("|").forEach((entry,index)=>{
      const [name,item,value] = entry.split(":");
      const [label,...options] = prompt.split("|");
      recipes.set(name,{group,index,label,options});
      catalog.push([category,name,light,dark,item,value,category+" · "+steps[1],
        label+" · "+options.join(" or "),...steps,...actions.split("|"),bindings]);
    });
  });
  return catalog.map(([category,name,light,dark,item,value,detail,note,a,b,c,d,next,add,finish,done,bindings]) => {
    const theme = {light:{primary:light,onPrimary:"#FFFFFF"},dark:{primary:dark,onPrimary:"#10201A"}};
    const state = {item,value,detail,note,quantity:1,checked:false,preference:"",memo:""};
    const component = (type,props) => ({type,props});
    const option = (label,options) => component("radioGroup",{bind:"preference",label,options});
    const check = label => component("checkbox",{label,bind:"checked"});
    const stat = (label,value,caption) => component("stat",{label,value,caption});
    const people = component("avatarGroup",{items:["Maya","Jules","Avery","Nora"].map(name=>({name}))});
    const recipe = recipes.get(name);
    function collectionParts({group,index,label,options}) {
      const summary = stat(a,value,item);
      const chart = component("chart",{kind:"bar",height:110,series:[{name:"Weekly views",values:[4,index+2,9,group+3,7]}]});
      const progress = current => component("stepper",{steps:[b,c,d],current});
      const row = component("listItem",{title:item,subtitle:value,overline:category});
      const rating = component("rating",{value:4+index/10});
      const parts = [
        [progress(0),summary,check("Exercise complete"),progress(2)],
        [rating,people,check("Send a reminder"),row],
        [row,rating,check("Include equipment cover"),summary],
        [people,row,component("quantity",{bind:"quantity",label:"Guests",min:1,max:5}),progress(2)],
        [rating,summary,check("Call on arrival"),row],
        [summary,progress(0),check("Session complete"),component("progress",{value:1})],
        [chart,row,check("Require signature"),progress(1)],
        [people,summary,check("Bring supplies"),people],
        [rating,row,check("Gift packaging"),summary],
        [row,rating,check("Gear packed"),progress(2)],
        [chart,rating,component("progress",{value:0.5}),row],
        [chart,people,check("Inspection complete"),progress(2)]
      ][group];
      parts[1] = {type:"column",props:{spacing:12},children:[parts[1],option(label,options)]};
      return parts;
    }
    const extras = recipe ? collectionParts(recipe) : {
      Fieldwork:[component("rating",{value:4.5}),option("Color",["Olive","Sand","Ink"]),
        component("quantity",{bind:"quantity",label:"Bags",min:1,max:6}),stat("Shipping","3–5 days","Standard delivery")],
      Ledger:[component("chart",{kind:"bar",series:[{name:"Spending",values:[80,145,120,55,93,72,102]}],height:110}),
        component("listItem",{title:"Sam Rivera",subtitle:"Checking · 1042",overline:"Saved recipient"}),
        component("textField",{bind:"memo",label:"Payment note",placeholder:"Dinner"}),stat("Reference","TX-0104","Demo ledger")],
      Saffron:[component("rating",{value:5}),option("Spice",["Mild","Medium","Extra hot"]),
        check("Leave at the door"),component("stepper",{steps:["Received","Preparing","On the way"],current:1})],
      Stride:[stat("Weekly target","3 / 5","Two more sessions"),option("Pace",["Gentle","Steady","Brisk"]),
        check("Warm-up complete"),component("progress",{value:1})],
      Circle:[component("chatRow",{name:"Maya",message:"Photo walk on Saturday",time:"9:20",unread:2}),people,
        component("chatBubble",{name:"Jules",text:"I’ll bring my camera!",mine:false}),component("chatBubble",{text:"👋",mine:true})],
      Harbour:[component("rating",{value:4.5}),component("listItem",{title:"Alfama",subtitle:"6 min walk from the tram"}),
        check("Request a quiet room"),component("listItem",{title:"Check-in · 15:00",subtitle:"Check-out · 11:00"})]
    }[name];
    const text = (text,style="bodyLarge",color) => ({type:"text",props:{text,style,...(color ? {color} : {})}});
    const button = (text,route) => ({type:"button",modifier:{fillWidth:true},props:{text},on:{click:[{do:"navigate",args:{route,replace:route==="home"}}]}});
    const card = (...children) => ({type:"card",props:{spacing:10},animate:{enter:"fade"},modifier:{fillWidth:true,padding:12},children});
    const ids = ["home",b.toLowerCase(),c.toLowerCase(),d.toLowerCase()];
    const pages = [
      [a,card(text("{{item}}","titleLarge"),text("{{value}}","headlineLarge","primary"),text("{{detail}}")),next],
      [b,card(text("{{item}}","headlineSmall"),text("{{detail}}"),text("{{note}}","titleMedium","primary")),add],
      [c,card(text("{{note}}","titleLarge"),text("{{item}}"),text("{{value}}","headlineMedium","primary")),finish],
      [d,card(text(done,"headlineMedium","primary"),text("{{note}}"),text("Sample activity · No external changes")),"Return to " + a.toLowerCase()]
    ];
    const screens = pages.map(([title,body,cta],i) => {
      const id = ids[i];
      const children = [text(name + "   /   0" + (i+1),"labelLarge","primary"),text(title,"headlineLarge"),body,button(cta,ids[(i+1)%4])];
      body.children.push(extras[i]);
      if (name==="Fieldwork" && i===2) body.children.push(text("Subtotal · ${{quantity * 48}}","titleMedium"));
      if (i===1 || i===2) children.push({type:"button",props:{variant:"text",text:"Back"},on:{click:[{do:"back"}]}});
      return {id,document:{schema:1,id,state,theme,root:{type:"column",modifier:{padding:24,fillWidth:true},props:{spacing:18,scroll:true},children}}};
    });
    return {category,name,light,dark,item,value,bindings,screens,steps:pages.map(p=>p[0])};
  });
}

// Each collection defines its own routes, prompts and sample content.
function kitCollections() {
  return [
    ["Learning","#384fa5","#b6caff","Courses Lesson Practice Certificate","Start lesson|Try exercise|Finish practice|Lesson completed","Study mode|Read|Listen","lessons and progress",
      "Lingua:Italian at the market:12 phrases|Tinker:Robotics basics:5 builds|Chroma:Watercolor skies:8 studies|Sonata:Piano chords:7 drills|Decimal:Algebra:16 problems|Orbit:Solar system:8 planets|Glyph:Calligraphy:26 letters|Kernel:Kotlin flows:6 labs|Atlas:World capitals:30 cards"],
    ["Appointments","#006866","#86ece0","Services Specialist Calendar Visit","Meet provider|Check times|Hold sample slot|Time held","Time|Morning|Afternoon","provider availability and reservations",
      "Shear:Hair styling:45 min|Polish:Nail art:30 min|Bright:Dental checkup:20 min|Paws:Vet visit:40 min|Focus:Eye exam:25 min|Restore:Physiotherapy:50 min|Bloom:Garden consultation:1 hour|Balance:Tax consultation:45 min|Still:Massage:90 min"],
    ["Rentals","#774421","#ffd09d","Inventory Equipment Dates Rental","See equipment|Select dates|Reserve sample|Rental reserved","Duration|One day|Weekend","stock and rental periods",
      "Aperture:Studio camera:$45/day|Pedal:Road bike:$18/day|Trailhead:Camping tent:$25/day|Current:Kayak:$20/day|Torque:Impact drill:$12/day|Frost:Snowboard:$35/day|Echo:Stage speakers:$80/day|Gala:Evening suit:$50/day|Drift:Camper van:$140/day"],
    ["Events","#843769","#ffbde6","Discover Lineup Tickets Pass","See lineup|Choose ticket|Issue demo pass|Pass ready","Ticket|General|Premium","event schedules and ticketing",
      "Cadence:Jazz festival:3 stages|Screening:Indie cinema:5 films|Summit:Design conference:12 talks|Arena:Basketball finals:2 teams|Curtain:Modern ballet:2 acts|Gather:Book fair:40 authors|Palette:Gallery opening:9 artists|Harvest:Farmers market:30 stalls|Laugh:Comedy night:6 acts"],
    ["Home services","#235d79","#acdeff","Services Estimate Access Booking","View estimate|Specify access|Simulate booking|Service scheduled","Access|Meet at door|Call first","service estimates and dispatch",
      "Spark:House cleaning:$90|Pipe:Sink repair:$65|Volt:Lighting installation:$85|Lawn:Mowing:$40|Coat:Wall painting:$220|Suds:Laundry pickup:$18|Latch:Lock replacement:$70|Nest:Furniture assembly:$55|Breeze:AC maintenance:$110"],
    ["Wellness","#32643e","#b2f3a7","Today Guide Session Journal","Read guide|Begin session|Log practice|Practice recorded","Rhythm|Gentle|Steady","daily activities and journals",
      "Inhale:Breathwork:4 min|Rest:Sleep stories:18 min|Dawn:Morning yoga:15 min|Reflect:Gratitude prompts:5 min|Quiet:Mindfulness:10 min|Pause:Eye breaks:2 min|Align:Posture reset:6 min|Ripple:Sound bath:25 min|Root:Walking meditation:12 min"],
    ["Logistics","#773a36","#ffbdb2","Shipments Parcel Handoff Tracking","Inspect shipment|Set handoff|Simulate pickup|Pickup recorded","Handoff|In person|Locker","parcel IDs and tracking events",
      "Relay:Local courier:2 stops|Crate:Freight pallet:240 kg|Chill:Cold chain:4 °C|Return:Shop returns:2 parcels|Bloomship:Flower delivery:12 stems|Press:Newspaper route:38 stops|Boxed:Moving supplies:10 boxes|Fleet:Auto parts:6 units|Archive:Document delivery:1 envelope"],
    ["Community","#674697","#dfc3ff","Causes Mission Signup Roster","View mission|Volunteer|Join sample roster|You joined","Shift|Early|Late","volunteer shifts and signups",
      "Shore:Beach cleanup:18 volunteers|Pantry:Food drive:46 bags|Canopy:Tree planting:120 trees|Haven:Animal shelter:8 kennels|Mentor:Homework club:14 students|Shelf:Library sorting:200 books|Patch:Community garden:9 plots|Repair:Fixing workshop:16 tools|Warmth:Winter clothing drive:55 coats"],
    ["Subscriptions","#775011","#ffe3a4","Boxes Contents Frequency Membership","See contents|Choose schedule|Preview membership|Membership preview","Frequency|Monthly|Quarterly","box contents and recurring orders",
      "Roast:Coffee sampler:$24|Steep:Loose leaf tea:$16|Leaf:Indoor plants:$28|Quill:Stationery:$14|Chapter:Mystery novels:$20|Spool:Knitting supplies:$32|Treat:Dog snacks:$18|Spice:Regional spices:$12|Vinyl:Record club:$36"],
    ["Outdoors","#245b50","#9eedd6","Explore Route Checklist Expedition","View route|Prepare gear|Start demo trip|Route saved","Group|Solo|Friends","route maps and trip records",
      "Ridge:Mountain hike:8 km|Tide:Coastal paddle:4 km|SummitRun:Trail run:12 km|Glide:Ski trail:6 km|Reef:Snorkeling cove:500 m|Feather:Birding walk:3 km|Compass:Orienteering:7 checkpoints|Boulder:Climbing circuit:9 routes|Starlight:Dark sky walk:2 km"],
    ["Media","#44488c","#cbcfff","Library Overview Player History","Open title|Start playback|Mark finished|Added to history","Speed|Normal|Fast","media URLs and playback history",
      "Signal:Science podcast:32 min|Beacon:Daily news:8 min|Reel:Short documentary:14 min|Fable:Audio fiction:45 min|Cuisine:Cooking show:22 min|Pitch:Startup interviews:38 min|Loop:Dance tutorial:9 min|Accent:Language radio:25 min|Lore:History series:52 min"],
    ["Operations","#37546a","#c4def4","Queue Assignment Inspection Report","See assignment|Inspect item|Submit sample|Report saved","Priority|Routine|Urgent","work orders and inspection results",
      "Hangar:Drone maintenance:8 checks|Cellar:Wine inventory:64 bottles|Workshop:Machine servicing:5 tasks|Dock:Boat inspection:12 checks|Solar:Panel audit:18 panels|Stockroom:Warehouse audit:80 bins|Studio:Print proofing:6 proofs|Estate:Property walkthrough:7 rooms|Orchard:Fruit grading:24 crates"]
  ];
}
