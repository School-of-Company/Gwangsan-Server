package team.startup.gwangsan.adapter.persistence.trade;

import jakarta.persistence.*;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;
import team.startup.gwangsan.adapter.persistence.member.MemberJpaEntity;
import team.startup.gwangsan.adapter.persistence.post.Product;
import team.startup.gwangsan.domain.trade.model.TradeStatus;

import java.time.LocalDateTime;

@Entity
@Getter
@NoArgsConstructor
@Table(name = "tbl_trade_complete",
        uniqueConstraints = {@UniqueConstraint(columnNames = {"product_id", "buyer_id", "seller_id", "status"})})
@EntityListeners(AuditingEntityListener.class)
public class TradeCompleteJpaEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "trade_id")
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_id", nullable = false)
    private Product product;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "buyer_id", referencedColumnName = "member_id", nullable = false)
    private MemberJpaEntity buyer;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "seller_id", referencedColumnName = "member_id", nullable = false)
    private MemberJpaEntity seller;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "completed_at")
    private LocalDateTime completedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private TradeStatus status;

    @Column(name = "requested_by_seller", nullable = false)
    private boolean requestedBySeller;

    @Column(name = "agreed_gwangsan")
    private Integer agreedGwangsan;

    @Builder
    public TradeCompleteJpaEntity(Product product, MemberJpaEntity buyer, MemberJpaEntity seller, TradeStatus status, boolean requestedBySeller,
                                  Integer agreedGwangsan) {
        this.agreedGwangsan = agreedGwangsan;
        this.product = product;
        this.buyer = buyer;
        this.seller = seller;
        this.status = status;
        this.requestedBySeller = requestedBySeller;
    }

    public void updateStatus(TradeStatus status) {
        this.status = status;
    }

    public void updateCompletedAt(LocalDateTime completedAt) {
        this.completedAt = completedAt;
    }
}