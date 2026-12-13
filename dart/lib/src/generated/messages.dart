// Auto-generated from messages.schema.json
// Version: 1.0.0
// DO NOT EDIT MANUALLY

import '../core/message.dart';

/// Buy or sell side
abstract class Side {
  /// Buy side
  static const int buy = 0;
  /// Sell side
  static const int sel = 1;
}

/// Trading venue
abstract class Venue {
  /// CME futures
  static const int cmemdfut = 0;
  /// Simulation mode
  static const int sim = 1;
}

/// Fill notification from SOM after order execution
///
/// Message ID: 35
/// Category: execution
class Fill extends Message {
  /// Order ID that was filled
  final int id;
  /// Symbol ID (0=ES, 1=NQ, 2=ESM, 3=NQM)
  final int sym;
  /// Side (0=BUY, 1=SEL)
  final int side;
  /// Fill size (number of contracts)
  final int sz;
  /// Fill price in 512ths (multiply by 512 for tick representation)
  final int px;
  /// Remaining quantity to be filled (0 = fully filled)
  final int stillToFill;

  Fill(this.id, this.sym, this.side, this.sz, this.px, this.stillToFill);

  @override
  String get messageType => 'Fill';

  @override
  Map<String, dynamic> toMap() => {
        'id': id,
        'sym': sym,
        'side': side,
        'sz': sz,
        'px': px,
        'still_to_fill': stillToFill,
      };

  static Fill fromMap(Map<String, dynamic> data) {
    return Fill(
      (data['id'] as num).toInt(),
      (data['sym'] as num).toInt(),
      (data['side'] as num).toInt(),
      (data['sz'] as num).toInt(),
      (data['px'] as num).toInt(),
      (data['still_to_fill'] as num).toInt(),
    );
  }
}

/// Subscribe to fill notifications from SOM
///
/// Message ID: 36
/// Category: subscription
class FillSubscribe extends Message {
  FillSubscribe();

  @override
  String get messageType => 'FillSubscribe';

  @override
  Map<String, dynamic> toMap() => {
      };

  static FillSubscribe fromMap(Map<String, dynamic> data) {
    return FillSubscribe();
  }
}

/// Best bid/best offer change from order book
///
/// Message ID: 22
/// Category: market_data
class BBBOChg extends Message {
  /// Transaction time (nanoseconds)
  final int txTime;
  /// Venue ID
  final int venue;
  /// Side (0=BUY, 1=SEL)
  final int side;
  /// Symbol ID
  final int sym;
  /// Best bid price in ticks
  final int bestBid;
  /// Best ask price in ticks
  final int bestAsk;

  BBBOChg(this.txTime, this.venue, this.side, this.sym, this.bestBid, this.bestAsk);

  @override
  String get messageType => 'BBBOChg';

  @override
  Map<String, dynamic> toMap() => {
        'tx_time': txTime,
        'venue': venue,
        'side': side,
        'sym': sym,
        'best_bid': bestBid,
        'best_ask': bestAsk,
      };

  static BBBOChg fromMap(Map<String, dynamic> data) {
    return BBBOChg(
      (data['tx_time'] as num).toInt(),
      (data['venue'] as num).toInt(),
      (data['side'] as num).toInt(),
      (data['sym'] as num).toInt(),
      (data['best_bid'] as num).toInt(),
      (data['best_ask'] as num).toInt(),
    );
  }
}

/// Add to position (triggers shadow lights)
///
/// Message ID: 71
/// Category: position
class AddToPos extends Message {
  /// Instrument name (e.g., ESH6)
  final String instrument;
  /// Side (0=BUY, 1=SEL)
  final int side;
  /// Size to add (contracts)
  final double sz;

  AddToPos(this.instrument, this.side, this.sz);

  @override
  String get messageType => 'AddToPos';

  @override
  Map<String, dynamic> toMap() => {
        'instrument': instrument,
        'side': side,
        'sz': sz,
      };

  static AddToPos fromMap(Map<String, dynamic> data) {
    return AddToPos(
      data['instrument'] as String,
      (data['side'] as num).toInt(),
      (data['sz'] as num).toDouble(),
    );
  }
}

/// Trading signal from strategy before order execution
///
/// Message ID: 250
/// Category: strategy
class TradingSignal extends Message {
  /// Unique signal ID (SIGNAL_SPX_930_timestamp)
  final String signalId;
  /// Strategy name (SPX_930, SPX_ON_LO, etc.)
  final String strategyId;
  /// Signal timestamp in milliseconds
  final int timestamp;
  /// Date in YYYY-MM-DD format
  final String date;
  /// Time in HH:MM:SS format
  final String time;
  /// Symbol (SPX, NQ, etc.)
  final String symbol;
  /// Position direction (LONG, SHORT, FLAT)
  final String direction;
  /// Position size (1.0, 2.0, etc.)
  final double signalStrength;
  /// Leverage multiplier (1.0x, 2.0x, 5.0x)
  final double leverage;
  /// Expected entry price when signal generated
  final double entryPrice;
  /// VIX level at signal time
  final double vixLevel;
  /// JSON string with signal calculation inputs
  final String signalInputs;

  TradingSignal(this.signalId, this.strategyId, this.timestamp, this.date, this.time, this.symbol, this.direction, this.signalStrength, this.leverage, this.entryPrice, this.vixLevel, this.signalInputs);

  @override
  String get messageType => 'TradingSignal';

  @override
  Map<String, dynamic> toMap() => {
        'signal_id': signalId,
        'strategy_id': strategyId,
        'timestamp': timestamp,
        'date': date,
        'time': time,
        'symbol': symbol,
        'direction': direction,
        'signal_strength': signalStrength,
        'leverage': leverage,
        'entry_price': entryPrice,
        'vix_level': vixLevel,
        'signal_inputs': signalInputs,
      };

  static TradingSignal fromMap(Map<String, dynamic> data) {
    return TradingSignal(
      data['signal_id'] as String,
      data['strategy_id'] as String,
      (data['timestamp'] as num).toInt(),
      data['date'] as String,
      data['time'] as String,
      data['symbol'] as String,
      data['direction'] as String,
      (data['signal_strength'] as num).toDouble(),
      (data['leverage'] as num).toDouble(),
      (data['entry_price'] as num).toDouble(),
      (data['vix_level'] as num).toDouble(),
      data['signal_inputs'] as String,
    );
  }
}

/// Factory for creating messages from type name and map data.
class GeneratedMessageFactory {
  /// Create a message from type name and data map.
  static Message? create(String type, Map<String, dynamic> data) {
    switch (type) {
      case 'Fill':
        return Fill.fromMap(data);
      case 'FillSubscribe':
        return FillSubscribe.fromMap(data);
      case 'BBBOChg':
        return BBBOChg.fromMap(data);
      case 'AddToPos':
        return AddToPos.fromMap(data);
      case 'TradingSignal':
        return TradingSignal.fromMap(data);
      default:
        return null;
    }
  }

  /// All registered message types.
  static const List<String> allTypes = [
    'Fill',
    'FillSubscribe',
    'BBBOChg',
    'AddToPos',
    'TradingSignal',
  ];
}
